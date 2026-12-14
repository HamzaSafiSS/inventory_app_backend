package com.company.inventory;

import com.company.inventory.background.application.BackgroundJobRequest;
import com.company.inventory.background.application.BackgroundJobScheduler;
import com.company.inventory.background.application.OutboxEventPublisher;
import com.company.inventory.background.application.OutboxEventRequest;
import com.company.inventory.background.infrastructure.BackgroundJobWorker;
import com.company.inventory.background.infrastructure.BackgroundMonitoringService;
import com.company.inventory.background.infrastructure.OutboxEventProcessor;
import com.company.inventory.background.infrastructure.RecurringMaintenanceScheduler;
import com.company.inventory.common.api.ApiPaths;
import com.company.inventory.identity.application.PlatformProvisioningPort;
import com.company.inventory.testing.Phase14TestHandlerConfig;
import com.company.inventory.testing.Phase14TestHandlerConfig.FlakyBackgroundJobHandler;
import com.company.inventory.testing.Phase14TestHandlerConfig.FlakyOutboxEventHandler;
import com.company.inventory.testing.PostgresIntegrationTest;
import com.company.inventory.testing.TestAuthNotificationConfig;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Phase 14 integration coverage: transactional outbox, notification creation/delivery, employee and
 * customer authorization boundaries, company isolation, background retries, and permanent failures.
 */
@PostgresIntegrationTest
@Import({TestAuthNotificationConfig.class, Phase14TestHandlerConfig.class})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class Phase14NotificationsIT {

    private static final String STRONG_PASS = "Str0ng!Passw0rd";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Autowired
    private PlatformProvisioningPort platformProvisioningPort;

    @Autowired
    private OutboxEventPublisher outboxEventPublisher;

    @Autowired
    private OutboxEventProcessor outboxEventProcessor;

    @Autowired
    private BackgroundJobWorker backgroundJobWorker;

    @Autowired
    private BackgroundJobScheduler backgroundJobScheduler;

    @Autowired
    private BackgroundMonitoringService backgroundMonitoringService;

    @Autowired
    private RecurringMaintenanceScheduler recurringMaintenanceScheduler;

    @Autowired
    private FlakyBackgroundJobHandler flakyBackgroundJobHandler;

    @Autowired
    private FlakyOutboxEventHandler flakyOutboxEventHandler;

    private UUID companyAId;
    private UUID companyBId;
    private UUID ownerAMembershipId;
    private UUID cashierAMembershipId;
    private UUID customerAId;
    private UUID customerBId;
    private String ownerAToken;
    private String cashierAToken;
    private String staffAToken;
    private String ownerBToken;
    private String portalAToken;
    private String portalBToken;
    private String superToken;

    @BeforeAll
    void setUpFixture() throws Exception {
        String suffix = shortRand();
        String superEmail = "p14-super-" + suffix + "@platform.et";
        platformProvisioningPort.provisionSuperAdmin("Phase14 SuperAdmin", superEmail, STRONG_PASS);
        superToken = loginInternal(superEmail, STRONG_PASS, null);

        companyAId = createCompany(superToken, "P14A-" + suffix, "Abay Notifications PLC");
        companyBId = createCompany(superToken, "P14B-" + suffix, "Awash Notifications PLC");

        UUID ownerRoleId = roleId("COMPANY_OWNER");
        UUID cashierRoleId = roleId("SALES_STAFF_CASHIER");
        UUID warehouseStaffRoleId = roleId("WAREHOUSE_STAFF");

        String ownerAEmail = "p14-owner-a-" + suffix + "@abay.et";
        String cashierAEmail = "p14-cashier-a-" + suffix + "@abay.et";
        String staffAEmail = "p14-staff-a-" + suffix + "@abay.et";
        String ownerBEmail = "p14-owner-b-" + suffix + "@awash.et";

        ownerAMembershipId = provisionUserWithMembership(companyAId, "Owner A", ownerAEmail, ownerRoleId);
        cashierAMembershipId = provisionUserWithMembership(companyAId, "Cashier A", cashierAEmail, cashierRoleId);
        provisionUserWithMembership(companyAId, "Warehouse Staff A", staffAEmail, warehouseStaffRoleId);
        provisionUserWithMembership(companyBId, "Owner B", ownerBEmail, ownerRoleId);

        ownerAToken = loginInternal(ownerAEmail, STRONG_PASS, companyAId);
        cashierAToken = loginInternal(cashierAEmail, STRONG_PASS, companyAId);
        staffAToken = loginInternal(staffAEmail, STRONG_PASS, companyAId);
        ownerBToken = loginInternal(ownerBEmail, STRONG_PASS, companyBId);

        customerAId = createCustomer(ownerAToken, "Customer A " + suffix, "customer-a-" + suffix + "@example.et");
        customerBId = createCustomer(ownerBToken, "Customer B " + suffix, "customer-b-" + suffix + "@example.et");

        UUID portalAAccountId = registerPortalAccount("Portal A " + suffix, "portal-a-" + suffix + "@example.et");
        UUID portalBAccountId = registerPortalAccount("Portal B " + suffix, "portal-b-" + suffix + "@example.et");
        linkPortalAccount(ownerAToken, customerAId, portalAAccountId);
        linkPortalAccount(ownerBToken, customerBId, portalBAccountId);
        portalAToken = loginPortal("portal-a-" + suffix + "@example.et");
        portalBToken = loginPortal("portal-b-" + suffix + "@example.et");

        // Isolate the tests from outbox/job rows accumulated by earlier test classes in the shared
        // integration database so polling helpers act only on rows created by this test class.
        jdbcTemplate.update(
                "UPDATE outbox_events SET status = 'PROCESSED', processed_at = NOW(), locked_at = NULL "
                        + "WHERE status IN ('PENDING', 'PROCESSING')");
        transactionTemplate.executeWithoutResult(status -> {
            jdbcTemplate.queryForObject("SELECT set_config('app.rls_scope', 'PLATFORM_ADMIN', true)", String.class);
            jdbcTemplate.update(
                    "UPDATE background_jobs SET status = 'CANCELLED', completed_at = NOW(), locked_at = NULL "
                            + "WHERE status IN ('PENDING', 'SCHEDULED', 'RETRY_PENDING', 'PROCESSING')");
        });
    }

    @Test
    void outboxEventsCommitAtomicallyWithTheBusinessTransaction() {
        UUID rolledBackAggregateId = UUID.randomUUID();
        UUID rolledBackEventId = transactionTemplate.execute(status -> {
            UUID eventId = outboxEventPublisher.publish(new OutboxEventRequest(
                    companyAId,
                    "SalesOrder",
                    rolledBackAggregateId,
                    "TEST_ATOMIC_EVENT",
                    Map.of("aggregateId", rolledBackAggregateId)
            ));
            status.setRollbackOnly();
            return eventId;
        });

        Integer rolledBackRows = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM outbox_events WHERE id = ?", Integer.class, rolledBackEventId);
        assertThat(rolledBackRows).isZero();

        UUID committedAggregateId = UUID.randomUUID();
        UUID committedEventId = transactionTemplate.execute(status -> outboxEventPublisher.publish(
                new OutboxEventRequest(
                        companyAId,
                        "SalesOrder",
                        committedAggregateId,
                        "TEST_ATOMIC_EVENT",
                        Map.of("aggregateId", committedAggregateId)
                )));
        String statusValue = jdbcTemplate.queryForObject(
                "SELECT status FROM outbox_events WHERE id = ?", String.class, committedEventId);
        assertThat(statusValue).isEqualTo("PENDING");
    }

    @Test
    void outboxProcessingCreatesEmployeeAndCustomerNotificationsIdempotently() {
        processOutboxUntilIdle();
        UUID orderId = UUID.randomUUID();
        String orderNumber = "SO-P14-" + shortRand();
        UUID firstEventId = publishOrderConfirmed(orderId, orderNumber);

        processOutboxUntilIdle();

        assertThat(countNotifications(companyAId, orderId, "IN_APP", "ORDER_CONFIRMED")).isEqualTo(3);
        assertThat(countNotifications(companyAId, orderId, "EMAIL", "ORDER_CONFIRMED")).isEqualTo(3);
        assertThat(platformQuery(
                "SELECT COUNT(*) FROM notifications WHERE company_id = ? AND related_entity_id = ? "
                        + "AND recipient_type = 'CUSTOMER' AND recipient_id = ?",
                Integer.class, companyAId, orderId, customerAId)).isEqualTo(2);
        assertThat(platformQuery(
                "SELECT COUNT(*) FROM background_jobs WHERE company_id = ? AND job_type = 'NOTIFICATION_EMAIL_DELIVERY'",
                Integer.class, companyAId)).isGreaterThanOrEqualTo(3);

        processBackgroundJobsUntilIdle();

        List<String> emailStatuses = platformStringList(
                "SELECT status FROM notifications WHERE company_id = ? AND related_entity_id = ? AND channel = 'EMAIL'",
                companyAId, orderId);
        assertThat(emailStatuses).hasSize(3).containsOnly("SENT");
        assertThat(platformQuery(
                "SELECT COUNT(*) FROM notification_deliveries d JOIN notifications n ON n.id = d.notification_id "
                        + "WHERE n.company_id = ? AND n.related_entity_id = ? AND d.status = 'SENT'",
                Integer.class, companyAId, orderId)).isGreaterThanOrEqualTo(6);

        // A second committed event for the same aggregate must not duplicate notifications.
        publishOrderConfirmed(orderId, orderNumber);
        processOutboxUntilIdle();
        assertThat(countNotifications(companyAId, orderId, "IN_APP", "ORDER_CONFIRMED")).isEqualTo(3);
        assertThat(countNotifications(companyAId, orderId, "EMAIL", "ORDER_CONFIRMED")).isEqualTo(3);

        // Re-delivery of the same outbox row is also safe.
        jdbcTemplate.update(
                "UPDATE outbox_events SET status = 'PENDING', processed_at = NULL, locked_at = NULL, "
                        + "next_attempt_at = NOW() WHERE id = ?",
                firstEventId);
        processOutboxUntilIdle();
        assertThat(countNotifications(companyAId, orderId, "IN_APP", "ORDER_CONFIRMED")).isEqualTo(3);
    }

    @Test
    void employeeInboxIsRecipientScopedAndCompanyIsolated() throws Exception {
        processOutboxUntilIdle();
        UUID orderId = UUID.randomUUID();
        publishOrderConfirmed(orderId, "SO-P14-ACCESS-" + shortRand());
        processOutboxUntilIdle();

        UUID ownerNotificationId = notificationIdForMembership(companyAId, orderId, ownerAMembershipId);
        UUID cashierNotificationId = notificationIdForMembership(companyAId, orderId, cashierAMembershipId);
        UUID customerNotificationId = notificationIdForCustomer(companyAId, orderId, customerAId);

        mockMvc.perform(get(ApiPaths.NOTIFICATIONS_BASE + "/" + ownerNotificationId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(ownerNotificationId.toString()));

        mockMvc.perform(get(ApiPaths.NOTIFICATIONS_BASE + "/" + ownerNotificationId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + cashierAToken))
                .andExpect(status().isNotFound());

        mockMvc.perform(get(ApiPaths.NOTIFICATIONS_BASE + "/" + ownerNotificationId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerBToken))
                .andExpect(status().isNotFound());

        mockMvc.perform(get(ApiPaths.NOTIFICATIONS_BASE + "/" + ownerNotificationId))
                .andExpect(status().isUnauthorized());

        JsonNode ownerInbox = readJson(mockMvc.perform(get(ApiPaths.NOTIFICATIONS_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .param("size", "100"))
                .andExpect(status().isOk())
                .andReturn());
        assertThat(idsFrom(ownerInbox)).contains(ownerNotificationId.toString());
        assertThat(idsFrom(ownerInbox)).doesNotContain(
                cashierNotificationId.toString(), customerNotificationId.toString());

        mockMvc.perform(get(ApiPaths.NOTIFICATIONS_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + staffAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(0));

        mockMvc.perform(get(ApiPaths.ADMIN_NOTIFICATIONS_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + cashierAToken))
                .andExpect(status().isForbidden());

        JsonNode adminList = readJson(mockMvc.perform(get(ApiPaths.ADMIN_NOTIFICATIONS_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .param("size", "100"))
                .andExpect(status().isOk())
                .andReturn());
        assertThat(idsFrom(adminList)).contains(ownerNotificationId.toString(), customerNotificationId.toString());

        JsonNode otherCompanyAdminList = readJson(mockMvc.perform(get(ApiPaths.ADMIN_NOTIFICATIONS_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerBToken)
                        .param("size", "100"))
                .andExpect(status().isOk())
                .andReturn());
        assertThat(idsFrom(otherCompanyAdminList)).doesNotContain(ownerNotificationId.toString());
    }

    @Test
    void customerPortalSeesOnlyLinkedCustomerNotifications() throws Exception {
        processOutboxUntilIdle();
        UUID orderId = UUID.randomUUID();
        publishOrderConfirmed(orderId, "SO-P14-PORTAL-" + shortRand());
        processOutboxUntilIdle();

        UUID customerNotificationId = notificationIdForCustomer(companyAId, orderId, customerAId);
        assertThat(customerNotificationId).isNotNull();

        mockMvc.perform(get(ApiPaths.CUSTOMER_PORTAL_NOTIFICATIONS_BASE + "/" + customerNotificationId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + portalAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(customerNotificationId.toString()));

        mockMvc.perform(get(ApiPaths.CUSTOMER_PORTAL_NOTIFICATIONS_BASE + "/" + customerNotificationId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + portalBToken))
                .andExpect(status().isNotFound());

        mockMvc.perform(get(ApiPaths.CUSTOMER_PORTAL_NOTIFICATIONS_BASE + "/" + customerNotificationId))
                .andExpect(status().isUnauthorized());

        JsonNode internalInbox = readJson(mockMvc.perform(get(ApiPaths.NOTIFICATIONS_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .param("size", "100"))
                .andExpect(status().isOk())
                .andReturn());
        assertThat(idsFrom(internalInbox)).doesNotContain(customerNotificationId.toString());

        mockMvc.perform(post(ApiPaths.CUSTOMER_PORTAL_NOTIFICATIONS_BASE + "/" + customerNotificationId + "/read")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + portalAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("READ"));

        mockMvc.perform(post(ApiPaths.CUSTOMER_PORTAL_NOTIFICATIONS_BASE + "/read-all")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + portalAToken))
                .andExpect(status().isOk());
    }

    @Test
    void customerPreferencesControlOptionalChannelsButNotMandatoryNotifications() throws Exception {
        JsonNode initial = readJson(mockMvc.perform(get(ApiPaths.CUSTOMER_PORTAL_BASE + "/notification-preferences")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + portalAToken))
                .andExpect(status().isOk())
                .andReturn());
        JsonNode orderCancelled = preferenceFor(initial, "ORDER_CANCELLED", "IN_APP");
        assertThat(orderCancelled).isNotNull();
        assertThat(orderCancelled.get("enabled").asBoolean()).isTrue();

        JsonNode updated = readJson(mockMvc.perform(put(ApiPaths.CUSTOMER_PORTAL_BASE + "/notification-preferences")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + portalAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("preferences", List.of(Map.of(
                                "notificationType", "ORDER_CANCELLED",
                                "channel", "IN_APP",
                                "enabled", false
                        ))))))
                .andExpect(status().isOk())
                .andReturn());
        assertThat(preferenceFor(updated, "ORDER_CANCELLED", "IN_APP").get("enabled").asBoolean()).isFalse();

        processOutboxUntilIdle();
        UUID orderId = UUID.randomUUID();
        publishEvent(companyAId, "SalesOrder", orderId, "ORDER_CANCELLED", Map.of(
                "orderId", orderId,
                "orderNumber", "SO-P14-PREF-" + shortRand(),
                "customerId", customerAId
        ));
        processOutboxUntilIdle();

        assertThat(platformQuery(
                "SELECT COUNT(*) FROM notifications WHERE company_id = ? AND related_entity_id = ? "
                        + "AND recipient_type = 'CUSTOMER' AND channel = 'IN_APP'",
                Integer.class, companyAId, orderId)).isZero();
        assertThat(platformQuery(
                "SELECT COUNT(*) FROM notifications WHERE company_id = ? AND related_entity_id = ? "
                        + "AND recipient_type = 'CUSTOMER' AND channel = 'EMAIL'",
                Integer.class, companyAId, orderId)).isEqualTo(1);

        mockMvc.perform(put(ApiPaths.CUSTOMER_PORTAL_BASE + "/notification-preferences")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + portalAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("preferences", List.of(Map.of(
                                "notificationType", "SYSTEM_JOB_FAILURE",
                                "channel", "IN_APP",
                                "enabled", false
                        ))))))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test
    void backgroundJobsRetryThenCompleteAndPermanentFailuresRaiseAdminAlerts() {
        processBackgroundJobsUntilIdle();
        flakyBackgroundJobHandler.failNext(1);
        UUID flakyJobId = transactionTemplate.execute(status -> backgroundJobScheduler.enqueue(
                new BackgroundJobRequest(
                        companyAId,
                        Phase14TestHandlerConfig.FLAKY_JOB_TYPE,
                        Map.of("key", "value"),
                        0,
                        Instant.now(),
                        "P14-FLAKY-" + shortRand(),
                        null
                )));

        processJobAttempt(flakyJobId);
        assertThat(jobStatus(flakyJobId)).isEqualTo("RETRY_PENDING");
        assertThat(jobAttemptCount(flakyJobId)).isEqualTo(1);
        assertThat(jobExecutionOutcomes(flakyJobId)).containsExactly("FAILED");

        assertThat(processJobUntilTerminal(flakyJobId)).isEqualTo("COMPLETED");
        assertThat(jobAttemptCount(flakyJobId)).isEqualTo(2);
        assertThat(jobExecutionOutcomes(flakyJobId)).containsExactly("FAILED", "SUCCESS");

        UUID unknownJobId = transactionTemplate.execute(status -> backgroundJobScheduler.enqueue(
                new BackgroundJobRequest(
                        companyAId,
                        "TEST_UNKNOWN_JOB_TYPE",
                        Map.of(),
                        0,
                        Instant.now(),
                        "P14-UNKNOWN-" + shortRand(),
                        null
                )));
        assertThat(processJobUntilTerminal(unknownJobId)).isEqualTo("FAILED");

        Integer alerts = platformQuery(
                "SELECT COUNT(*) FROM notifications WHERE company_id = ? AND notification_type = 'SYSTEM_JOB_FAILURE' "
                        + "AND recipient_type = 'INTERNAL_USER'",
                Integer.class, companyAId);
        assertThat(alerts).isGreaterThanOrEqualTo(1);
    }

    @Test
    void outboxFailuresRetryAndPermanentFailuresRaiseAdminAlerts() {
        processOutboxUntilIdle();
        flakyOutboxEventHandler.failNext(1);
        UUID aggregateId = UUID.randomUUID();
        UUID flakyEventId = publishEvent(companyAId, "TestAggregate", aggregateId,
                Phase14TestHandlerConfig.FLAKY_OUTBOX_TYPE, Map.of());

        processOutboxAttempt(flakyEventId);
        assertThat(outboxStatus(flakyEventId)).isEqualTo("PENDING");
        assertThat(outboxAttemptCount(flakyEventId)).isEqualTo(1);
        assertThat(outboxLastError(flakyEventId)).contains("Simulated retryable outbox failure");

        assertThat(processOutboxUntilTerminal(flakyEventId)).isEqualTo("PROCESSED");
        UUID permanentAggregateId = UUID.randomUUID();
        UUID permanentEventId = publishEvent(companyAId, "TestAggregate", permanentAggregateId,
                Phase14TestHandlerConfig.PERMANENT_OUTBOX_TYPE, Map.of());
        assertThat(processOutboxUntilTerminal(permanentEventId)).isEqualTo("FAILED");

        Integer alerts = platformQuery(
                "SELECT COUNT(*) FROM notifications WHERE company_id = ? AND notification_type = 'SYSTEM_JOB_FAILURE' "
                        + "AND recipient_type = 'INTERNAL_USER' AND body LIKE '%TEST_PERMANENT_OUTBOX%'",
                Integer.class, companyAId);
        assertThat(alerts).isGreaterThanOrEqualTo(1);
    }

    @Test
    void employeeInboxReadStatePreferencesAndAdminNotificationSummaryWork() throws Exception {
        processOutboxUntilIdle();
        UUID orderId = UUID.randomUUID();
        publishOrderConfirmed(orderId, "SO-P14-READ-" + shortRand());
        processOutboxUntilIdle();

        UUID ownerNotificationId = notificationIdForMembership(companyAId, orderId, ownerAMembershipId);
        assertThat(ownerNotificationId).isNotNull();

        mockMvc.perform(post(ApiPaths.NOTIFICATIONS_BASE + "/" + ownerNotificationId + "/read")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("READ"))
                .andExpect(jsonPath("$.data.readAt").isNotEmpty());

        JsonNode unreadAfterSingleRead = readJson(mockMvc.perform(get(ApiPaths.NOTIFICATIONS_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .param("unreadOnly", "true")
                        .param("size", "100"))
                .andExpect(status().isOk())
                .andReturn());
        assertThat(idsFrom(unreadAfterSingleRead)).doesNotContain(ownerNotificationId.toString());

        mockMvc.perform(post(ApiPaths.NOTIFICATIONS_BASE + "/read-all")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken))
                .andExpect(status().isOk());

        mockMvc.perform(get(ApiPaths.NOTIFICATIONS_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .param("unreadOnly", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(0));

        // Employee preferences: opt out of optional channel, reject disabling mandatory alert.
        mockMvc.perform(get(ApiPaths.NOTIFICATION_PREFERENCES_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + cashierAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.preferences").isArray());

        JsonNode updated = readJson(mockMvc.perform(put(ApiPaths.NOTIFICATION_PREFERENCES_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + cashierAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("preferences", List.of(Map.of(
                                "notificationType", "PAYMENT_RECORDED",
                                "channel", "IN_APP",
                                "enabled", false
                        ))))))
                .andExpect(status().isOk())
                .andReturn());
        assertThat(preferenceFor(updated, "PAYMENT_RECORDED", "IN_APP").get("enabled").asBoolean()).isFalse();

        mockMvc.perform(put(ApiPaths.NOTIFICATION_PREFERENCES_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + cashierAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("preferences", List.of(Map.of(
                                "notificationType", "PAYMENT_RECORDED",
                                "channel", "IN_APP",
                                "enabled", true
                        ))))))
                .andExpect(status().isOk());

        mockMvc.perform(put(ApiPaths.NOTIFICATION_PREFERENCES_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + cashierAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("preferences", List.of(Map.of(
                                "notificationType", "SYSTEM_JOB_FAILURE",
                                "channel", "IN_APP",
                                "enabled", false
                        ))))))
                .andExpect(status().isUnprocessableEntity());

        // Admin notification summary exposes counts without bodies or addresses.
        mockMvc.perform(get(ApiPaths.ADMIN_NOTIFICATIONS_BASE + "/summary")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + cashierAToken))
                .andExpect(status().isForbidden());

        mockMvc.perform(get(ApiPaths.ADMIN_NOTIFICATIONS_BASE + "/summary")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.companyId").value(companyAId.toString()))
                .andExpect(jsonPath("$.data.readCount").isNumber())
                .andExpect(jsonPath("$.data.deliveryAttemptsTotal").isNumber());
    }

    @Test
    void adminAndPlatformBackgroundMonitoringEnforceRlsIsolationRecoveryAndAudit() throws Exception {
        processBackgroundJobsUntilIdle();
        UUID failedJobId = transactionTemplate.execute(status -> backgroundJobScheduler.enqueue(
                new BackgroundJobRequest(
                        companyAId,
                        "TEST_ADMIN_RETRY_UNKNOWN",
                        Map.of("sensitive", "masked"),
                        1,
                        Instant.now(),
                        "P14-ADMIN-FAIL-" + shortRand(),
                        null
                )));
        assertThat(processJobUntilTerminal(failedJobId)).isEqualTo("FAILED");

        UUID futureJobId = transactionTemplate.execute(status -> backgroundJobScheduler.enqueue(
                new BackgroundJobRequest(
                        companyAId,
                        Phase14TestHandlerConfig.FLAKY_JOB_TYPE,
                        Map.of(),
                        0,
                        Instant.now().plus(1, ChronoUnit.HOURS),
                        "P14-CANCEL-" + shortRand(),
                        null
                )));
        assertThat(jobStatus(futureJobId)).isEqualTo("SCHEDULED");

        UUID companyBJobId = transactionTemplate.execute(status -> backgroundJobScheduler.enqueue(
                new BackgroundJobRequest(
                        companyBId,
                        Phase14TestHandlerConfig.FLAKY_JOB_TYPE,
                        Map.of(),
                        0,
                        Instant.now().plus(1, ChronoUnit.HOURS),
                        "P14-B-JOB-" + shortRand(),
                        null
                )));

        UUID platformJobId = transactionTemplate.execute(status -> backgroundJobScheduler.enqueue(
                new BackgroundJobRequest(
                        null,
                        "TEST_PLATFORM_SCOPE_JOB",
                        Map.of(),
                        0,
                        Instant.now().plus(1, ChronoUnit.HOURS),
                        "P14-PLAT-JOB-" + shortRand(),
                        null
                )));

        // Cashier cannot view/manage background jobs or outbox events.
        mockMvc.perform(get(ApiPaths.ADMIN_BACKGROUND_JOBS_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + cashierAToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(ApiPaths.ADMIN_OUTBOX_EVENTS_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + cashierAToken))
                .andExpect(status().isForbidden());

        // Company A admin sees Company A jobs (verifying RLS context fix) and never Company B or platform jobs.
        JsonNode companyAJobs = readJson(mockMvc.perform(get(ApiPaths.ADMIN_BACKGROUND_JOBS_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .param("size", "100"))
                .andExpect(status().isOk())
                .andReturn());
        assertThat(idsFrom(companyAJobs)).contains(failedJobId.toString(), futureJobId.toString());
        assertThat(idsFrom(companyAJobs)).doesNotContain(companyBJobId.toString(), platformJobId.toString());

        // Cross-tenant detail/retry/cancel returns 404.
        mockMvc.perform(get(ApiPaths.ADMIN_BACKGROUND_JOBS_BASE + "/" + companyBJobId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken))
                .andExpect(status().isNotFound());
        mockMvc.perform(get(ApiPaths.ADMIN_BACKGROUND_JOBS_BASE + "/" + platformJobId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken))
                .andExpect(status().isNotFound());

        mockMvc.perform(get(ApiPaths.ADMIN_BACKGROUND_JOBS_BASE + "/" + failedJobId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.job.status").value("FAILED"))
                .andExpect(jsonPath("$.data.executions.length()").value(1));

        mockMvc.perform(get(ApiPaths.ADMIN_BACKGROUND_JOBS_BASE + "/summary")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.companyId").value(companyAId.toString()))
                .andExpect(jsonPath("$.data.failedJobs").isNumber())
                .andExpect(jsonPath("$.data.outboxWorkerId").isNotEmpty())
                .andExpect(jsonPath("$.data.jobWorkerId").isNotEmpty());

        // Retry failed job and cancel scheduled job.
        mockMvc.perform(post(ApiPaths.ADMIN_BACKGROUND_JOBS_BASE + "/" + failedJobId + "/retry")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("reason", "Manual test retry"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.job.status").value("PENDING"));

        mockMvc.perform(post(ApiPaths.ADMIN_BACKGROUND_JOBS_BASE + "/" + futureJobId + "/cancel")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("reason", "No longer needed"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.job.status").value("CANCELLED"));

        // Company A outbox endpoint returns Company A events only.
        UUID companyAOutboxId = publishEvent(companyAId, "SalesOrder", UUID.randomUUID(), "ORDER_CREATED", Map.of());
        UUID companyBOutboxId = publishEvent(companyBId, "SalesOrder", UUID.randomUUID(), "ORDER_CREATED", Map.of());
        JsonNode companyAOutbox = readJson(mockMvc.perform(get(ApiPaths.ADMIN_OUTBOX_EVENTS_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .param("size", "100"))
                .andExpect(status().isOk())
                .andReturn());
        assertThat(idsFrom(companyAOutbox)).contains(companyAOutboxId.toString());
        assertThat(idsFrom(companyAOutbox)).doesNotContain(companyBOutboxId.toString());

        // Super Administrator platform monitoring is accessible only to SUPER_ADMIN and audited.
        mockMvc.perform(get(ApiPaths.PLATFORM_BACKGROUND_JOBS_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken))
                .andExpect(status().isForbidden());

        JsonNode platformJobs = readJson(mockMvc.perform(get(ApiPaths.PLATFORM_BACKGROUND_JOBS_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + superToken)
                        .param("size", "100"))
                .andExpect(status().isOk())
                .andReturn());
        assertThat(idsFrom(platformJobs)).contains(
                failedJobId.toString(), companyBJobId.toString(), platformJobId.toString());

        mockMvc.perform(get(ApiPaths.PLATFORM_BACKGROUND_JOBS_BASE + "/" + failedJobId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + superToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.job.id").value(failedJobId.toString()));

        mockMvc.perform(get(ApiPaths.PLATFORM_BACKGROUND_JOBS_BASE + "/summary")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + superToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.companyId").doesNotExist())
                .andExpect(jsonPath("$.data.schedulingEnabled").isBoolean());

        JsonNode platformOutbox = readJson(mockMvc.perform(get(ApiPaths.PLATFORM_OUTBOX_EVENTS_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + superToken)
                        .param("size", "100"))
                .andExpect(status().isOk())
                .andReturn());
        assertThat(idsFrom(platformOutbox)).contains(companyAOutboxId.toString(), companyBOutboxId.toString());

        Integer superAdminAuditEvents = platformQuery(
                "SELECT COUNT(*) FROM audit_events WHERE actor_type = 'SUPER_ADMIN' "
                        + "AND action IN ('PLATFORM_BACKGROUND_JOBS_VIEWED', 'PLATFORM_BACKGROUND_JOB_VIEWED', "
                        + "'PLATFORM_BACKGROUND_SUMMARY_VIEWED', 'PLATFORM_OUTBOX_EVENTS_VIEWED')",
                Integer.class);
        assertThat(superAdminAuditEvents).isGreaterThanOrEqualTo(4);

        // Clean up test jobs so they don't affect subsequent test assertions.
        platformUpdate(
                "UPDATE background_jobs SET status = 'CANCELLED', completed_at = NOW() WHERE id IN (?, ?, ?, ?)",
                failedJobId, futureJobId, companyBJobId, platformJobId);
        jdbcTemplate.update(
                "UPDATE outbox_events SET status = 'PROCESSED', processed_at = NOW() WHERE id IN (?, ?)",
                companyAOutboxId, companyBOutboxId);
    }

    @Test
    void scheduledJobsStaleRecoveryAndConcurrentWorkersAreSafe() throws Exception {
        processBackgroundJobsUntilIdle();
        processOutboxUntilIdle();

        // 1. Future-scheduled job starts as SCHEDULED and executes only once due.
        UUID scheduledJobId = transactionTemplate.execute(status -> backgroundJobScheduler.enqueue(
                new BackgroundJobRequest(
                        companyAId,
                        Phase14TestHandlerConfig.FLAKY_JOB_TYPE,
                        Map.of(),
                        0,
                        Instant.now().plus(30, ChronoUnit.MINUTES),
                        "P14-SCHED-" + shortRand(),
                        null
                )));
        assertThat(jobStatus(scheduledJobId)).isEqualTo("SCHEDULED");
        backgroundJobWorker.processDueJobs();
        assertThat(jobStatus(scheduledJobId)).isEqualTo("SCHEDULED");

        platformUpdate(
                "UPDATE background_jobs SET scheduled_at = NOW() - INTERVAL '1 minute' WHERE id = ?",
                scheduledJobId);
        backgroundJobWorker.processDueJobs();
        assertThat(jobStatus(scheduledJobId)).isEqualTo("COMPLETED");

        // 2. Stale lock recovery: recoverable attempt retries to COMPLETED; exhausted lock fails & alerts.
        UUID staleRecoverableJobId = transactionTemplate.execute(status -> backgroundJobScheduler.enqueue(
                new BackgroundJobRequest(
                        companyAId,
                        Phase14TestHandlerConfig.FLAKY_JOB_TYPE,
                        Map.of(),
                        0,
                        Instant.now(),
                        "P14-STALE-REC-" + shortRand(),
                        3
                )));
        platformUpdate(
                "UPDATE background_jobs SET status = 'PROCESSING', attempt_count = 1, "
                        + "locked_at = NOW() - INTERVAL '20 minutes', locked_by = 'crashed-worker' WHERE id = ?",
                staleRecoverableJobId);
        backgroundJobWorker.processDueJobs();
        assertThat(jobStatus(staleRecoverableJobId)).isEqualTo("COMPLETED");

        UUID staleExhaustedJobId = transactionTemplate.execute(status -> backgroundJobScheduler.enqueue(
                new BackgroundJobRequest(
                        companyAId,
                        Phase14TestHandlerConfig.FLAKY_JOB_TYPE,
                        Map.of(),
                        0,
                        Instant.now(),
                        "P14-STALE-EXH-" + shortRand(),
                        1
                )));
        platformUpdate(
                "UPDATE background_jobs SET status = 'PROCESSING', attempt_count = 1, "
                        + "locked_at = NOW() - INTERVAL '20 minutes', locked_by = 'crashed-worker' WHERE id = ?",
                staleExhaustedJobId);
        backgroundJobWorker.processDueJobs();
        assertThat(jobStatus(staleExhaustedJobId)).isEqualTo("FAILED");
        assertThat(jobExecutionOutcomes(staleExhaustedJobId)).containsExactly("FAILED");
        assertThat(platformQuery(
                "SELECT COUNT(*) FROM notifications WHERE company_id = ? AND related_entity_id = ? "
                        + "AND notification_type = 'SYSTEM_JOB_FAILURE'",
                Integer.class, companyAId, staleExhaustedJobId)).isGreaterThanOrEqualTo(1);

        // 3. Stale outbox lock recovery when attempts are exhausted alerts admins.
        UUID staleOutboxId = publishEvent(companyAId, "TestAggregate", UUID.randomUUID(),
                "TEST_STALE_OUTBOX", Map.of());
        jdbcTemplate.update(
                "UPDATE outbox_events SET status = 'PROCESSING', attempt_count = 5, "
                        + "locked_at = NOW() - INTERVAL '20 minutes', locked_by = 'crashed-outbox' WHERE id = ?",
                staleOutboxId);
        outboxEventProcessor.processPendingEvents();
        assertThat(outboxStatus(staleOutboxId)).isEqualTo("FAILED");
        assertThat(platformQuery(
                "SELECT COUNT(*) FROM notifications WHERE company_id = ? AND related_entity_id = ? "
                        + "AND notification_type = 'SYSTEM_JOB_FAILURE'",
                Integer.class, companyAId, staleOutboxId)).isGreaterThanOrEqualTo(1);

        // 4. Multi-worker concurrency: two workers claim a batch simultaneously with zero duplicate executions.
        List<UUID> concurrentJobIds = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            UUID jobId = transactionTemplate.execute(status -> backgroundJobScheduler.enqueue(
                    new BackgroundJobRequest(
                            companyAId,
                            Phase14TestHandlerConfig.FLAKY_JOB_TYPE,
                            Map.of("batch", true),
                            0,
                            Instant.now(),
                            "P14-CONC-" + shortRand(),
                            null
                    )));
            concurrentJobIds.add(jobId);
        }
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            Callable<Integer> workerTask = () -> backgroundJobWorker.processDueJobs();
            List<Future<Integer>> futures = pool.invokeAll(List.of(workerTask, workerTask));
            int totalProcessed = futures.get(0).get() + futures.get(1).get();
            assertThat(totalProcessed).isEqualTo(10);
        }
        for (UUID jobId : concurrentJobIds) {
            assertThat(jobStatus(jobId)).isEqualTo("COMPLETED");
            assertThat(jobExecutionOutcomes(jobId)).containsExactly("SUCCESS");
        }
    }

    @Test
    void recurringMaintenanceJobsAndOperationalAlertsExecuteSafely() {
        processBackgroundJobsUntilIdle();
        jdbcTemplate.update("DELETE FROM scheduler_locks");
        platformUpdate(
                "UPDATE background_jobs SET idempotency_key = NULL "
                        + "WHERE company_id IS NULL AND idempotency_key LIKE 'RECURRING_%'");

        // Prepare an expired idempotency record beyond the retention grace window.
        UUID expiredIdempotencyId = UUID.randomUUID();
        jdbcTemplate.update(
                "INSERT INTO idempotency_records (id, scope_key, company_id, operation_key, idempotency_key, "
                        + "request_hash, status, expires_at) VALUES (?, ?, ?, 'TEST_OP', ?, 'hash', 'COMPLETED', "
                        + "NOW() - INTERVAL '3 hours')",
                expiredIdempotencyId, companyAId.toString(), companyAId, "P14-IDEMP-" + shortRand()
        );

        // Prepare an expired online order + stock reservation for Company A.
        UUID expiredOrderId = UUID.randomUUID();
        UUID expiredReservationId = UUID.randomUUID();
        String orderNumber = "SO-EXP-" + shortRand();
        platformUpdate(
                "INSERT INTO sales_orders (id, company_id, order_number, order_source, customer_id, "
                        + "customer_name_snapshot, total_payable_amount, outstanding_balance, status, "
                        + "reservation_id, reservation_policy_snapshot, reservation_expires_at) "
                        + "VALUES (?, ?, ?, 'CUSTOMER_PORTAL', ?, 'Customer A', 100.0000, 100.0000, 'CONFIRMED', "
                        + "?, 'ONLINE_TIMED_EXPIRY', NOW() - INTERVAL '10 minutes')",
                expiredOrderId, companyAId, orderNumber, customerAId, expiredReservationId);
        platformUpdate(
                "INSERT INTO stock_reservations (id, company_id, reservation_reference, reference_type, "
                        + "reference_id, reservation_policy, status, expires_at) "
                        + "VALUES (?, ?, ?, 'SALES_ORDER', ?, 'ONLINE_TIMED_EXPIRY', 'ACTIVE', "
                        + "NOW() - INTERVAL '10 minutes')",
                expiredReservationId, companyAId, orderNumber, expiredOrderId);

        // Coordinated tick acquires locks once and suppresses immediate duplicate tick.
        int firstTickScheduled = recurringMaintenanceScheduler.enqueueDueMaintenanceJobs();
        int secondTickScheduled = recurringMaintenanceScheduler.enqueueDueMaintenanceJobs();
        assertThat(firstTickScheduled).isEqualTo(2);
        assertThat(secondTickScheduled).isZero();

        processBackgroundJobsUntilIdle();

        Integer remainingIdempotency = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM idempotency_records WHERE id = ?",
                Integer.class, expiredIdempotencyId);
        assertThat(remainingIdempotency).isZero();

        String expiredOrderStatus = platformQuery(
                "SELECT status FROM sales_orders WHERE id = ?", String.class, expiredOrderId);
        String expiredReservationStatus = platformQuery(
                "SELECT status FROM stock_reservations WHERE id = ?", String.class, expiredReservationId);
        assertThat(expiredOrderStatus).isEqualTo("EXPIRED");
        assertThat(expiredReservationStatus).isEqualTo("EXPIRED");

        // Operational monitoring detects stuck/long-running jobs and notifies admins.
        UUID stuckJobId = transactionTemplate.execute(status -> backgroundJobScheduler.enqueue(
                new BackgroundJobRequest(
                        companyAId,
                        Phase14TestHandlerConfig.FLAKY_JOB_TYPE,
                        Map.of(),
                        0,
                        Instant.now(),
                        "P14-LONG-RUN-" + shortRand(),
                        null
                )));
        platformUpdate(
                "UPDATE background_jobs SET status = 'PROCESSING', locked_at = NOW() - INTERVAL '10 minutes', "
                        + "locked_by = 'slow-worker' WHERE id = ?",
                stuckJobId);
        int alertsRaised = backgroundMonitoringService.evaluateOperationalHealth();
        assertThat(alertsRaised).isGreaterThanOrEqualTo(1);
        assertThat(platformQuery(
                "SELECT COUNT(*) FROM notifications WHERE company_id = ? "
                        + "AND notification_type = 'SYSTEM_OPERATIONAL_ALERT'",
                Integer.class, companyAId)).isGreaterThanOrEqualTo(1);

        platformUpdate(
                "UPDATE background_jobs SET status = 'CANCELLED', completed_at = NOW(), locked_at = NULL WHERE id = ?",
                stuckJobId);
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private UUID publishOrderConfirmed(UUID orderId, String orderNumber) {
        return publishEvent(companyAId, "SalesOrder", orderId, "ORDER_CONFIRMED", Map.of(
                "orderId", orderId,
                "orderNumber", orderNumber,
                "customerId", customerAId
        ));
    }

    private UUID publishEvent(UUID companyId, String aggregateType, UUID aggregateId,
                              String eventType, Map<String, Object> payload) {
        return transactionTemplate.execute(status -> outboxEventPublisher.publish(
                new OutboxEventRequest(companyId, aggregateType, aggregateId, eventType, payload)));
    }

    private void processOutboxUntilIdle() {
        for (int i = 0; i < 25; i++) {
            Integer pending = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM outbox_events WHERE status IN ('PENDING', 'PROCESSING') "
                            + "AND next_attempt_at <= NOW()",
                    Integer.class);
            if (pending == null || pending == 0) {
                return;
            }
            outboxEventProcessor.processPendingEvents();
        }
    }

    /**
     * Processes a single outbox event until it reaches a terminal state, advancing any retry delay
     * so tests never depend on wall-clock backoff windows.
     */
    private String processOutboxUntilTerminal(UUID eventId) {
        for (int i = 0; i < 10; i++) {
            String status = outboxStatus(eventId);
            if ("PROCESSED".equals(status) || "FAILED".equals(status)) {
                return status;
            }
            jdbcTemplate.update(
                    "UPDATE outbox_events SET next_attempt_at = NOW() - INTERVAL '1 minute', "
                            + "locked_at = NULL, locked_by = NULL WHERE id = ? AND status = 'PENDING'",
                    eventId);
            outboxEventProcessor.processPendingEvents();
        }
        return outboxStatus(eventId);
    }

    private void processOutboxAttempt(UUID eventId) {
        for (int i = 0; i < 10 && outboxAttemptCount(eventId) == 0; i++) {
            jdbcTemplate.update(
                    "UPDATE outbox_events SET next_attempt_at = NOW() - INTERVAL '1 minute', "
                            + "locked_at = NULL, locked_by = NULL WHERE id = ? AND status = 'PENDING'",
                    eventId);
            outboxEventProcessor.processPendingEvents();
        }
    }

    private void processJobAttempt(UUID jobId) {
        for (int i = 0; i < 10 && jobAttemptCount(jobId) == 0; i++) {
            platformUpdate(
                    "UPDATE background_jobs SET scheduled_at = NOW() - INTERVAL '1 minute' "
                            + "WHERE id = ? AND status IN ('PENDING', 'RETRY_PENDING')",
                    jobId);
            backgroundJobWorker.processDueJobs();
        }
    }

    private String processJobUntilTerminal(UUID jobId) {
        for (int i = 0; i < 10; i++) {
            String status = jobStatus(jobId);
            if ("COMPLETED".equals(status) || "FAILED".equals(status) || "CANCELLED".equals(status)) {
                return status;
            }
            platformUpdate(
                    "UPDATE background_jobs SET scheduled_at = NOW() - INTERVAL '1 minute' "
                            + "WHERE id = ? AND status IN ('PENDING', 'RETRY_PENDING')",
                    jobId);
            backgroundJobWorker.processDueJobs();
        }
        return jobStatus(jobId);
    }

    private void processBackgroundJobsUntilIdle() {
        for (int i = 0; i < 25; i++) {
            Integer due = platformQuery(
                    "SELECT COUNT(*) FROM background_jobs WHERE status IN ('PENDING', 'RETRY_PENDING') "
                            + "AND scheduled_at <= NOW()",
                    Integer.class);
            if (due == null || due == 0) {
                return;
            }
            backgroundJobWorker.processDueJobs();
        }
    }

    private long countNotifications(UUID companyId, UUID relatedEntityId, String channel, String type) {
        Long count = platformQuery(
                "SELECT COUNT(*) FROM notifications WHERE company_id = ? AND related_entity_id = ? "
                        + "AND channel = ? AND notification_type = ?",
                Long.class, companyId, relatedEntityId, channel, type);
        return count == null ? 0 : count;
    }

    private UUID notificationIdForMembership(UUID companyId, UUID relatedEntityId, UUID membershipId) {
        return platformQuery(
                "SELECT id FROM notifications WHERE company_id = ? AND related_entity_id = ? "
                        + "AND channel = 'IN_APP' AND recipient_membership_id = ?",
                UUID.class, companyId, relatedEntityId, membershipId);
    }

    private UUID notificationIdForCustomer(UUID companyId, UUID relatedEntityId, UUID customerId) {
        return platformQuery(
                "SELECT id FROM notifications WHERE company_id = ? AND related_entity_id = ? "
                        + "AND channel = 'IN_APP' AND recipient_type = 'CUSTOMER' AND recipient_id = ?",
                UUID.class, companyId, relatedEntityId, customerId);
    }

    private String jobStatus(UUID jobId) {
        return platformQuery(
                "SELECT status FROM background_jobs WHERE id = ?", String.class, jobId);
    }

    private int jobAttemptCount(UUID jobId) {
        Integer attempt = platformQuery(
                "SELECT attempt_count FROM background_jobs WHERE id = ?", Integer.class, jobId);
        return attempt == null ? 0 : attempt;
    }

    private List<String> jobExecutionOutcomes(UUID jobId) {
        return platformStringList(
                "SELECT outcome FROM background_job_executions WHERE job_id = ? ORDER BY attempt_number",
                jobId);
    }

    private <T> T platformQuery(String sql, Class<T> type, Object... args) {
        return transactionTemplate.execute(status -> {
            jdbcTemplate.queryForObject("SELECT set_config('app.rls_scope', 'PLATFORM_ADMIN', true)", String.class);
            return jdbcTemplate.queryForObject(sql, type, args);
        });
    }

    private List<String> platformStringList(String sql, Object... args) {
        return transactionTemplate.execute(status -> {
            jdbcTemplate.queryForObject("SELECT set_config('app.rls_scope', 'PLATFORM_ADMIN', true)", String.class);
            return jdbcTemplate.queryForList(sql, String.class, args);
        });
    }

    private void platformUpdate(String sql, Object... args) {
        transactionTemplate.executeWithoutResult(status -> {
            jdbcTemplate.queryForObject("SELECT set_config('app.rls_scope', 'PLATFORM_ADMIN', true)", String.class);
            jdbcTemplate.update(sql, args);
        });
    }

    private String outboxStatus(UUID eventId) {
        return jdbcTemplate.queryForObject(
                "SELECT status FROM outbox_events WHERE id = ?", String.class, eventId);
    }

    private int outboxAttemptCount(UUID eventId) {
        Integer attempt = jdbcTemplate.queryForObject(
                "SELECT attempt_count FROM outbox_events WHERE id = ?", Integer.class, eventId);
        return attempt == null ? 0 : attempt;
    }

    private String outboxLastError(UUID eventId) {
        return jdbcTemplate.queryForObject(
                "SELECT last_error FROM outbox_events WHERE id = ?", String.class, eventId);
    }

    private JsonNode preferenceFor(JsonNode response, String notificationType, String channel) {
        for (JsonNode item : response.get("data").get("preferences")) {
            if (notificationType.equals(item.get("notificationType").asText())
                    && channel.equals(item.get("channel").asText())) {
                return item;
            }
        }
        return null;
    }

    private List<String> idsFrom(JsonNode response) {
        List<String> ids = new java.util.ArrayList<>();
        for (JsonNode item : response.get("data").get("items")) {
            ids.add(item.get("id").asString());
        }
        return ids;
    }

    private UUID createCompany(String superToken, String code, String name) throws Exception {
        MvcResult res = mockMvc.perform(post(ApiPaths.PLATFORM_BASE + "/companies")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + superToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("companyCode", code, "companyName", name))))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(readJson(res).get("data").get("id").asString());
    }

    private UUID createCustomer(String token, String name, String email) throws Exception {
        MvcResult res = mockMvc.perform(post(ApiPaths.CUSTOMERS_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "customerType", "INDIVIDUAL",
                                "customerName", name,
                                "email", email
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(readJson(res).get("data").get("id").asString());
    }

    private UUID registerPortalAccount(String fullName, String email) throws Exception {
        MvcResult res = mockMvc.perform(post(ApiPaths.CUSTOMER_PORTAL_BASE + "/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("fullName", fullName, "email", email, "password", STRONG_PASS))))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(readJson(res).get("data").get("id").asString());
    }

    private void linkPortalAccount(String token, UUID customerId, UUID accountId) throws Exception {
        mockMvc.perform(post(ApiPaths.CUSTOMERS_BASE + "/" + customerId + "/portal-links")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("customerAccountId", accountId))))
                .andExpect(status().isCreated());
    }

    private String loginPortal(String email) throws Exception {
        MvcResult res = mockMvc.perform(post(ApiPaths.CUSTOMER_PORTAL_BASE + "/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", email, "password", STRONG_PASS))))
                .andExpect(status().isOk())
                .andReturn();
        return readJson(res).get("data").get("accessToken").asString();
    }

    private UUID roleId(String roleCode) {
        return jdbcTemplate.queryForObject(
                "SELECT id FROM roles WHERE role_code = ? AND company_id IS NULL",
                UUID.class,
                roleCode
        );
    }

    private UUID provisionUserWithMembership(UUID companyId, String fullName, String email, UUID roleId) {
        String hash = new BCryptPasswordEncoder(10).encode(STRONG_PASS);
        UUID userId = UUID.randomUUID();
        jdbcTemplate.update(
                "INSERT INTO users (id, full_name, email, password_hash, account_status, is_email_verified, "
                        + "is_phone_verified, failed_login_attempts) "
                        + "VALUES (?, ?, ?, ?, 'ACTIVE', true, false, 0)",
                userId, fullName, email.toLowerCase(), hash
        );
        UUID membershipId = UUID.randomUUID();
        transactionTemplate.executeWithoutResult(status -> {
            jdbcTemplate.queryForObject("SELECT set_config('app.rls_scope', 'PLATFORM_ADMIN', true)", String.class);
            jdbcTemplate.update(
                    "INSERT INTO memberships (id, company_id, user_id, status, joined_at) "
                            + "VALUES (?, ?, ?, 'ACTIVE', CURRENT_TIMESTAMP)",
                    membershipId, companyId, userId
            );
            jdbcTemplate.update(
                    "INSERT INTO membership_roles (id, company_id, membership_id, role_id, assigned_at) "
                            + "VALUES (?, ?, ?, ?, CURRENT_TIMESTAMP)",
                    UUID.randomUUID(), companyId, membershipId, roleId
            );
        });
        return membershipId;
    }

    private String loginInternal(String email, String password, UUID companyId) throws Exception {
        Map<String, Object> body = companyId != null
                ? Map.of("email", email, "password", password, "companyId", companyId)
                : Map.of("email", email, "password", password);
        MvcResult res = mockMvc.perform(post(ApiPaths.AUTH_BASE + "/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(body)))
                .andExpect(status().isOk())
                .andReturn();
        return readJson(res).get("data").get("accessToken").asString();
    }

    private String json(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
    }

    private JsonNode readJson(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }

    private String shortRand() {
        return UUID.randomUUID().toString().substring(0, 8);
    }
}
