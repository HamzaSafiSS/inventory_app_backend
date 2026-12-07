package com.company.inventory;

import com.company.inventory.background.application.OutboxEventPublisher;
import com.company.inventory.background.application.OutboxEventRequest;
import com.company.inventory.common.api.ApiPaths;
import com.company.inventory.common.application.idempotency.IdempotencyResult;
import com.company.inventory.common.application.idempotency.IdempotencyService;
import com.company.inventory.common.exception.ConflictException;
import com.company.inventory.common.infrastructure.PlatformBaselineInfo;
import com.company.inventory.common.web.HttpHeaderConstants;
import com.company.inventory.tenant.application.TenantContextPort;
import com.company.inventory.testing.PostgresIntegrationTest;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Verifies real PostgreSQL connectivity, Flyway V1 & V2 migrations, Hibernate ddl-auto=validate,
 * RLS transaction-local context, idempotency replay/conflict, outbox transaction requirement,
 * and end-to-end HTTP endpoints without Docker or Testcontainers.
 */
@PostgresIntegrationTest
class InventoryIntegrationIT {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Autowired
    private TenantContextPort tenantContextPort;

    @Autowired
    private IdempotencyService idempotencyService;

    @Autowired
    private OutboxEventPublisher outboxEventPublisher;

    @Test
    void flywayMigrationsAndBaselineEntityAreValidatedAgainstPostgres() {
        PlatformBaselineInfo baseline = entityManager.find(PlatformBaselineInfo.class, (short) 1);

        assertThat(baseline).isNotNull();
        assertThat(baseline.getBaselineVersion()).isEqualTo("1.0.0-phase4");
        assertThat(baseline.getDefaultCurrency()).isEqualTo("ETB");
        assertThat(baseline.getInitializedAt()).isNotNull();
    }

    @Test
    void postgresRlsContextIsScopedToTransactionAndClearedAfterCommit() {
        UUID companyId = UUID.randomUUID();

        UUID observedInsideTx = transactionTemplate.execute(status -> {
            tenantContextPort.applyTransactionTenantContext(companyId);
            return tenantContextPort.readDatabaseCompanyContext().orElse(null);
        });

        assertThat(observedInsideTx).isEqualTo(companyId);
        assertThat(tenantContextPort.readDatabaseCompanyContext()).isEmpty();
    }

    @Test
    void idempotencyServicePersistsAndReplaysRealPostgresRecords() {
        UUID companyId = UUID.randomUUID();
        String key = "it-idem-" + UUID.randomUUID();
        Map<String, String> reqPayload = Map.of("orderId", "ORD-900");

        IdempotencyResult<SampleConfirmResult> first = idempotencyService.execute(
                companyId,
                "CONFIRM_ORDER",
                key,
                reqPayload,
                200,
                SampleConfirmResult.class,
                () -> new SampleConfirmResult("CONFIRMED")
        );

        IdempotencyResult<SampleConfirmResult> replay = idempotencyService.execute(
                companyId,
                "CONFIRM_ORDER",
                key,
                reqPayload,
                200,
                SampleConfirmResult.class,
                () -> new SampleConfirmResult("SHOULD_NOT_EXECUTE")
        );

        assertThat(first.replayed()).isFalse();
        assertThat(replay.replayed()).isTrue();
        assertThat(replay.payload()).isEqualTo(new SampleConfirmResult("CONFIRMED"));

        assertThatThrownBy(() -> idempotencyService.execute(
                companyId,
                "CONFIRM_ORDER",
                key,
                Map.of("orderId", "DIFFERENT"),
                200,
                SampleConfirmResult.class,
                () -> new SampleConfirmResult("CONFLICT")
        )).isInstanceOf(ConflictException.class);
    }

    record SampleConfirmResult(String status) {
    }

    @Test
    void outboxPublisherRequiresActiveTransactionAndPersistsInSameTransaction() {
        UUID companyId = UUID.randomUUID();
        UUID aggregateId = UUID.randomUUID();
        OutboxEventRequest request = new OutboxEventRequest(
                companyId,
                "SalesOrder",
                aggregateId,
                "SalesOrderConfirmed",
                Map.of("total", "1500.00")
        );

        assertThatThrownBy(() -> outboxEventPublisher.publish(request))
                .isInstanceOf(IllegalTransactionStateException.class);

        UUID eventId = transactionTemplate.execute(status -> outboxEventPublisher.publish(request));
        assertThat(eventId).isNotNull();

        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM outbox_events WHERE id = ?",
                Integer.class,
                eventId
        );
        assertThat(count).isEqualTo(1);
    }

    @Test
    void healthAndSecurityAndHeaderValidationWorkEndToEnd() throws Exception {
        mockMvc.perform(get(ApiPaths.HEALTH))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.status").value("UP"))
                .andExpect(jsonPath("$.data.databaseStatus").value("UP"))
                .andExpect(jsonPath("$.data.defaultCurrency").value("ETB"));

        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));

        mockMvc.perform(get(ApiPaths.HEALTH)
                        .header(HttpHeaderConstants.COMPANY_ID_HEADER, "bad-uuid"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.data").value(nullValue()))
                .andExpect(jsonPath("$.errors[0].code").value("INVALID_COMPANY_HEADER"));

        mockMvc.perform(get(ApiPaths.CUSTOMER_PORTAL_BASE + "/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.errors[0].code").value("UNAUTHORIZED"));
    }
}
