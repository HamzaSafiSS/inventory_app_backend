package com.company.inventory.notification.infrastructure;

import com.company.inventory.testing.PostgresRepositoryTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@PostgresRepositoryTest
class Phase14RlsIsolationRepositoryIT {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void enforcesRlsDeduplicationCompositeFksAndAppendOnlyJobExecutions() {
        UUID companyA = UUID.randomUUID();
        UUID companyB = UUID.randomUUID();
        UUID userA = UUID.randomUUID();
        UUID userB = UUID.randomUUID();
        UUID templateA = UUID.randomUUID();
        UUID templateB = UUID.randomUUID();
        UUID prefA = UUID.randomUUID();
        UUID prefB = UUID.randomUUID();
        UUID notificationA = UUID.randomUUID();
        UUID notificationB = UUID.randomUUID();
        UUID deliveryA = UUID.randomUUID();
        UUID deliveryB = UUID.randomUUID();
        UUID jobA = UUID.randomUUID();
        UUID jobB = UUID.randomUUID();
        UUID platformJob = UUID.randomUUID();
        UUID execA = UUID.randomUUID();
        UUID execB = UUID.randomUUID();
        UUID platformExec = UUID.randomUUID();

        try {
            transactionTemplate.executeWithoutResult(status -> {
                jdbcTemplate.queryForObject("SELECT set_config('app.rls_scope', 'PLATFORM_ADMIN', true)", String.class);
                jdbcTemplate.update(
                        "INSERT INTO companies (id, company_code, company_name, default_currency, default_language, status) "
                                + "VALUES (?, ?, 'P14 RLS Co A', 'ETB', 'en', 'ACTIVE')",
                        companyA, "P14RA-" + shortId(companyA)
                );
                jdbcTemplate.update(
                        "INSERT INTO companies (id, company_code, company_name, default_currency, default_language, status) "
                                + "VALUES (?, ?, 'P14 RLS Co B', 'ETB', 'en', 'ACTIVE')",
                        companyB, "P14RB-" + shortId(companyB)
                );
                jdbcTemplate.update(
                        "INSERT INTO notification_templates (id, company_id, template_code, notification_type, channel, subject, body, variables, language, is_active, is_mandatory, template_version) "
                                + "VALUES (?, ?, 'RLS_TMPL', 'ORDER_CONFIRMED', 'IN_APP', 'Sub A', 'Body A', '', 'en', true, false, 1)",
                        templateA, companyA
                );
                jdbcTemplate.update(
                        "INSERT INTO notification_templates (id, company_id, template_code, notification_type, channel, subject, body, variables, language, is_active, is_mandatory, template_version) "
                                + "VALUES (?, ?, 'RLS_TMPL', 'ORDER_CONFIRMED', 'IN_APP', 'Sub B', 'Body B', '', 'en', true, false, 1)",
                        templateB, companyB
                );
                jdbcTemplate.update(
                        "INSERT INTO notification_preferences (id, company_id, recipient_type, recipient_id, notification_type, channel, is_enabled) "
                                + "VALUES (?, ?, 'INTERNAL_USER', ?, 'ORDER_CONFIRMED', 'IN_APP', false)",
                        prefA, companyA, userA
                );
                jdbcTemplate.update(
                        "INSERT INTO notification_preferences (id, company_id, recipient_type, recipient_id, notification_type, channel, is_enabled) "
                                + "VALUES (?, ?, 'INTERNAL_USER', ?, 'ORDER_CONFIRMED', 'IN_APP', true)",
                        prefB, companyB, userB
                );
                jdbcTemplate.update(
                        "INSERT INTO notifications (id, company_id, recipient_type, recipient_id, channel, notification_type, body, status, deduplication_key) "
                                + "VALUES (?, ?, 'INTERNAL_USER', ?, 'IN_APP', 'ORDER_CONFIRMED', 'Body A', 'DELIVERED', ?)",
                        notificationA, companyA, userA, "dedup-a-" + shortId(notificationA)
                );
                jdbcTemplate.update(
                        "INSERT INTO notifications (id, company_id, recipient_type, recipient_id, channel, notification_type, body, status, deduplication_key) "
                                + "VALUES (?, ?, 'INTERNAL_USER', ?, 'IN_APP', 'ORDER_CONFIRMED', 'Body B', 'DELIVERED', ?)",
                        notificationB, companyB, userB, "dedup-b-" + shortId(notificationB)
                );
                jdbcTemplate.update(
                        "INSERT INTO notification_deliveries (id, company_id, notification_id, channel, attempt_number, status, provider_reference) "
                                + "VALUES (?, ?, ?, 'IN_APP', 1, 'SENT', 'IN_APP')",
                        deliveryA, companyA, notificationA
                );
                jdbcTemplate.update(
                        "INSERT INTO notification_deliveries (id, company_id, notification_id, channel, attempt_number, status, provider_reference) "
                                + "VALUES (?, ?, ?, 'IN_APP', 1, 'SENT', 'IN_APP')",
                        deliveryB, companyB, notificationB
                );
                jdbcTemplate.update(
                        "INSERT INTO background_jobs (id, company_id, job_type, status, priority, payload, attempt_count, max_attempts) "
                                + "VALUES (?, ?, 'TEST_JOB', 'COMPLETED', 0, '{}', 1, 3)",
                        jobA, companyA
                );
                jdbcTemplate.update(
                        "INSERT INTO background_jobs (id, company_id, job_type, status, priority, payload, attempt_count, max_attempts) "
                                + "VALUES (?, ?, 'TEST_JOB', 'COMPLETED', 0, '{}', 1, 3)",
                        jobB, companyB
                );
                jdbcTemplate.update(
                        "INSERT INTO background_jobs (id, company_id, job_type, status, priority, payload, attempt_count, max_attempts, idempotency_key) "
                                + "VALUES (?, NULL, 'MAINTENANCE_IDEMPOTENCY_CLEANUP', 'COMPLETED', 0, '{}', 1, 3, ?)",
                        platformJob, "PLAT-KEY-" + shortId(platformJob)
                );
                jdbcTemplate.update(
                        "INSERT INTO background_job_executions (id, company_id, job_id, attempt_number, outcome, worker_id, started_at, finished_at, duration_ms) "
                                + "VALUES (?, ?, ?, 1, 'SUCCESS', 'w-a', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 5)",
                        execA, companyA, jobA
                );
                jdbcTemplate.update(
                        "INSERT INTO background_job_executions (id, company_id, job_id, attempt_number, outcome, worker_id, started_at, finished_at, duration_ms) "
                                + "VALUES (?, ?, ?, 1, 'SUCCESS', 'w-b', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 5)",
                        execB, companyB, jobB
                );
                jdbcTemplate.update(
                        "INSERT INTO background_job_executions (id, company_id, job_id, attempt_number, outcome, worker_id, started_at, finished_at, duration_ms) "
                                + "VALUES (?, NULL, ?, 1, 'SUCCESS', 'w-p', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 5)",
                        platformExec, platformJob
                );
            });

            // Company A RLS context sees only Company A rows (plus platform templates, never platform jobs).
            transactionTemplate.executeWithoutResult(status -> {
                jdbcTemplate.queryForObject("SELECT set_config('app.current_company_id', ?, true)", String.class, companyA.toString());

                assertThat(jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM notification_templates WHERE id IN (?, ?)",
                        Integer.class, templateA, templateB)).isEqualTo(1);
                assertThat(jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM notification_templates WHERE company_id IS NULL",
                        Integer.class)).isGreaterThanOrEqualTo(15);
                assertThat(jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM notification_preferences WHERE id IN (?, ?)",
                        Integer.class, prefA, prefB)).isEqualTo(1);
                assertThat(jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM notifications WHERE id IN (?, ?)",
                        Integer.class, notificationA, notificationB)).isEqualTo(1);
                assertThat(jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM notification_deliveries WHERE id IN (?, ?)",
                        Integer.class, deliveryA, deliveryB)).isEqualTo(1);
                assertThat(jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM background_jobs WHERE id IN (?, ?, ?)",
                        Integer.class, jobA, jobB, platformJob)).isEqualTo(1);
                assertThat(jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM background_job_executions WHERE id IN (?, ?, ?)",
                        Integer.class, execA, execB, platformExec)).isEqualTo(1);
            });

            // Tenant session cannot insert global (company_id IS NULL) templates or jobs.
            assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(status -> {
                jdbcTemplate.queryForObject("SELECT set_config('app.current_company_id', ?, true)", String.class, companyA.toString());
                jdbcTemplate.update(
                        "INSERT INTO notification_templates (id, company_id, template_code, notification_type, channel, body, language) "
                                + "VALUES (?, NULL, 'ILLEGAL_GLOBAL', 'ORDER_CONFIRMED', 'IN_APP', 'x', 'en')",
                        UUID.randomUUID()
                );
            })).isInstanceOf(DataAccessException.class);

            assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(status -> {
                jdbcTemplate.queryForObject("SELECT set_config('app.current_company_id', ?, true)", String.class, companyA.toString());
                jdbcTemplate.update(
                        "INSERT INTO background_jobs (id, company_id, job_type, status, priority, attempt_count, max_attempts) "
                                + "VALUES (?, NULL, 'ILLEGAL_GLOBAL', 'PENDING', 0, 0, 3)",
                        UUID.randomUUID()
                );
            })).isInstanceOf(DataAccessException.class);

            // Composite FK blocks cross-tenant notification delivery insert.
            assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(status -> {
                jdbcTemplate.queryForObject("SELECT set_config('app.rls_scope', 'PLATFORM_ADMIN', true)", String.class);
                jdbcTemplate.update(
                        "INSERT INTO notification_deliveries (id, company_id, notification_id, channel, attempt_number, status) "
                                + "VALUES (?, ?, ?, 'IN_APP', 2, 'SENT')",
                        UUID.randomUUID(), companyA, notificationB
                );
            })).isInstanceOf(DataAccessException.class);

            // Platform-level idempotency unique index prevents duplicate keys when company_id IS NULL.
            assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(status -> {
                jdbcTemplate.queryForObject("SELECT set_config('app.rls_scope', 'PLATFORM_ADMIN', true)", String.class);
                String dupKey = "DUP-PLAT-" + shortId(platformJob);
                jdbcTemplate.update(
                        "INSERT INTO background_jobs (id, company_id, job_type, status, priority, attempt_count, max_attempts, idempotency_key) "
                                + "VALUES (?, NULL, 'TEST', 'PENDING', 0, 0, 3, ?)",
                        UUID.randomUUID(), dupKey
                );
                jdbcTemplate.update(
                        "INSERT INTO background_jobs (id, company_id, job_type, status, priority, attempt_count, max_attempts, idempotency_key) "
                                + "VALUES (?, NULL, 'TEST', 'PENDING', 0, 0, 3, ?)",
                        UUID.randomUUID(), dupKey
                );
            })).isInstanceOf(DataAccessException.class);

            // Append-only trigger blocks update/delete on background_job_executions.
            assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(status -> {
                jdbcTemplate.queryForObject("SELECT set_config('app.rls_scope', 'PLATFORM_ADMIN', true)", String.class);
                jdbcTemplate.update(
                        "UPDATE background_job_executions SET worker_id = 'tampered' WHERE id = ?",
                        execA
                );
            })).isInstanceOf(DataAccessException.class);
        } finally {
            transactionTemplate.executeWithoutResult(status -> {
                jdbcTemplate.queryForObject("SELECT set_config('app.rls_scope', 'PLATFORM_ADMIN', true)", String.class);
                jdbcTemplate.update(
                        "DELETE FROM notification_deliveries WHERE company_id IN (?, ?)",
                        companyA, companyB
                );
                jdbcTemplate.update(
                        "DELETE FROM notifications WHERE company_id IN (?, ?)",
                        companyA, companyB
                );
                jdbcTemplate.update(
                        "DELETE FROM notification_preferences WHERE company_id IN (?, ?)",
                        companyA, companyB
                );
                jdbcTemplate.update(
                        "DELETE FROM notification_templates WHERE company_id IN (?, ?)",
                        companyA, companyB
                );
            });
        }
    }

    private static String shortId(UUID id) {
        return id.toString().substring(0, 8);
    }
}

