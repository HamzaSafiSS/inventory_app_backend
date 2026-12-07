package com.company.inventory.common.infrastructure.idempotency;

import com.company.inventory.common.application.idempotency.IdempotencyResult;
import com.company.inventory.common.config.AppProperties;
import com.company.inventory.common.exception.BadRequestException;
import com.company.inventory.common.exception.ConflictException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class JpaIdempotencyServiceTest {

    @Mock
    private IdempotencyRecordRepository repository;

    private final JsonMapper jsonMapper = JsonMapper.builder().build();
    private final Instant fixedNow = Instant.parse("2026-12-07T06:00:00Z");
    private JpaIdempotencyService service;

    @BeforeEach
    void setUp() {
        AppProperties properties = new AppProperties(
                "Test",
                "ETB",
                new AppProperties.CorsProperties(List.of("http://localhost:5173")),
                new AppProperties.OpenApiProperties(false, "API", "v1", "Desc"),
                new AppProperties.PaginationProperties(20, 100),
                new AppProperties.IdempotencyProperties(24)
        );
        service = new JpaIdempotencyService(
                repository,
                jsonMapper,
                properties,
                Clock.fixed(fixedNow, ZoneOffset.UTC)
        );
    }

    @Test
    void executesAndStoresRecordOnFirstRequestThenReplaysSameResult() {
        UUID companyId = UUID.randomUUID();
        Map<String, Object> payload = Map.of("orderId", "ORD-100");
        AtomicInteger executions = new AtomicInteger(0);

        when(repository.findByScopeKeyAndOperationKeyAndIdempotencyKey(companyId.toString(), "CONFIRM_ORDER", "key-1"))
                .thenReturn(Optional.empty());
        when(repository.saveAndFlush(any(IdempotencyRecordEntity.class)))
                .thenAnswer(inv -> inv.getArgument(0));
        when(repository.save(any(IdempotencyRecordEntity.class)))
                .thenAnswer(inv -> inv.getArgument(0));

        IdempotencyResult<SampleOutcome> first = service.execute(
                companyId,
                "CONFIRM_ORDER",
                "key-1",
                payload,
                200,
                SampleOutcome.class,
                () -> {
                    executions.incrementAndGet();
                    return new SampleOutcome("CONFIRMED");
                }
        );

        assertThat(first.replayed()).isFalse();
        assertThat(first.httpStatus()).isEqualTo(200);
        assertThat(first.payload()).isEqualTo(new SampleOutcome("CONFIRMED"));
        assertThat(executions.get()).isEqualTo(1);

        // Simulate subsequent replay finding the persisted COMPLETED record
        IdempotencyRecordEntity stored = new IdempotencyRecordEntity(
                companyId.toString(),
                companyId,
                "CONFIRM_ORDER",
                "key-1",
                sha256(jsonMapper.writeValueAsString(payload)),
                fixedNow.plusSeconds(3600)
        );
        stored.markCompleted(200, "{\"status\":\"CONFIRMED\"}");
        when(repository.findByScopeKeyAndOperationKeyAndIdempotencyKey(companyId.toString(), "CONFIRM_ORDER", "key-1"))
                .thenReturn(Optional.of(stored));

        IdempotencyResult<SampleOutcome> replayed = service.execute(
                companyId,
                "CONFIRM_ORDER",
                "key-1",
                payload,
                200,
                SampleOutcome.class,
                () -> {
                    executions.incrementAndGet();
                    return new SampleOutcome("SHOULD_NOT_RUN");
                }
        );

        assertThat(replayed.replayed()).isTrue();
        assertThat(replayed.payload()).isEqualTo(new SampleOutcome("CONFIRMED"));
        assertThat(executions.get()).isEqualTo(1);
    }

    @Test
    void throwsConflictWhenReusedWithDifferentPayload() {
        UUID companyId = UUID.randomUUID();
        IdempotencyRecordEntity stored = new IdempotencyRecordEntity(
                companyId.toString(),
                companyId,
                "CONFIRM_ORDER",
                "key-2",
                sha256("{\"orderId\":\"ORD-1\"}"),
                fixedNow.plusSeconds(3600)
        );
        stored.markCompleted(200, "{\"status\":\"CONFIRMED\"}");

        when(repository.findByScopeKeyAndOperationKeyAndIdempotencyKey(companyId.toString(), "CONFIRM_ORDER", "key-2"))
                .thenReturn(Optional.of(stored));

        assertThatThrownBy(() -> service.execute(
                companyId,
                "CONFIRM_ORDER",
                "key-2",
                Map.of("orderId", "ORD-2"),
                200,
                SampleOutcome.class,
                () -> new SampleOutcome("X")
        )).isInstanceOf(ConflictException.class);
    }

    @Test
    void deletesExpiredRecordAndExecutesFreshly() {
        UUID companyId = UUID.randomUUID();
        IdempotencyRecordEntity expired = new IdempotencyRecordEntity(
                companyId.toString(),
                companyId,
                "CONFIRM_ORDER",
                "key-exp",
                "old-hash",
                fixedNow.minusSeconds(10)
        );

        when(repository.findByScopeKeyAndOperationKeyAndIdempotencyKey(companyId.toString(), "CONFIRM_ORDER", "key-exp"))
                .thenReturn(Optional.of(expired));
        when(repository.saveAndFlush(any(IdempotencyRecordEntity.class)))
                .thenAnswer(inv -> inv.getArgument(0));
        when(repository.save(any(IdempotencyRecordEntity.class)))
                .thenAnswer(inv -> inv.getArgument(0));

        IdempotencyResult<SampleOutcome> result = service.execute(
                companyId,
                "CONFIRM_ORDER",
                "key-exp",
                Map.of("orderId", "ORD-3"),
                201,
                SampleOutcome.class,
                () -> new SampleOutcome("CREATED")
        );

        verify(repository).delete(expired);
        verify(repository).flush();
        assertThat(result.replayed()).isFalse();
        assertThat(result.httpStatus()).isEqualTo(201);
    }

    @Test
    void translatesConcurrentInsertCollisionIntoConflictException() {
        when(repository.findByScopeKeyAndOperationKeyAndIdempotencyKey("PLATFORM", "OP", "key-race"))
                .thenReturn(Optional.empty());
        when(repository.saveAndFlush(any(IdempotencyRecordEntity.class)))
                .thenThrow(new DataIntegrityViolationException("uq_idempotency_scope_op_key"));

        assertThatThrownBy(() -> service.execute(
                null,
                "OP",
                "key-race",
                "payload",
                200,
                SampleOutcome.class,
                () -> new SampleOutcome("X")
        )).isInstanceOf(ConflictException.class);
    }

    @Test
    void rejectsMissingOrOversizedKeys() {
        assertThatThrownBy(() -> service.execute(null, "OP", " ", "p", 200, SampleOutcome.class, () -> null))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.execute(null, "OP", "a".repeat(129), "p", 200, SampleOutcome.class, () -> null))
                .isInstanceOf(BadRequestException.class);
    }

    private static String sha256(String value) {
        try {
            byte[] bytes = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return java.util.HexFormat.of().formatHex(bytes);
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
    }

    record SampleOutcome(String status) {
    }
}

