package com.company.inventory.audit.infrastructure;

import com.company.inventory.audit.domain.AuditActorType;
import com.company.inventory.audit.domain.AuditEventEntity;
import com.company.inventory.audit.domain.AuditOutcome;
import com.company.inventory.testing.PostgresRepositoryTest;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@PostgresRepositoryTest
class AuditEventRepositoryIT {

    @Autowired
    private AuditEventRepository auditEventRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private EntityManager entityManager;

    @Test
    void enforcesImmutabilityRlsAndTriggerAndCompanyIsolation() {
        UUID companyA = UUID.randomUUID();
        UUID companyB = UUID.randomUUID();

        jdbcTemplate.queryForObject("SELECT set_config('app.rls_scope', 'AUTH_FLOW', true)", String.class);
        jdbcTemplate.queryForObject("SELECT set_config('app.current_company_id', ?, true)", String.class, companyA.toString());

        AuditEventEntity eventA = auditEventRepository.saveAndFlush(new AuditEventEntity(
                companyA,
                UUID.randomUUID(),
                AuditActorType.INTERNAL_USER,
                "TEST_AUDIT_ACTION_A",
                "Company",
                companyA,
                null,
                "{\"k\":\"v\"}",
                "127.0.0.1",
                "corr-1",
                AuditOutcome.SUCCESS,
                null,
                Instant.now()
        ));

        jdbcTemplate.queryForObject("SELECT set_config('app.current_company_id', ?, true)", String.class, companyB.toString());
        AuditEventEntity eventB = auditEventRepository.saveAndFlush(new AuditEventEntity(
                companyB,
                UUID.randomUUID(),
                AuditActorType.INTERNAL_USER,
                "TEST_AUDIT_ACTION_B",
                "Company",
                companyB,
                null,
                null,
                "127.0.0.1",
                "corr-2",
                AuditOutcome.SUCCESS,
                null,
                Instant.now()
        ));

        entityManager.clear();

        // Under Company B RLS, Company A's audit event is completely invisible
        jdbcTemplate.queryForObject("SELECT set_config('app.rls_scope', '', true)", String.class);
        jdbcTemplate.queryForObject("SELECT set_config('app.current_company_id', ?, true)", String.class, companyB.toString());
        assertThat(auditEventRepository.findByIdAndCompanyId(eventA.getId(), companyA)).isEmpty();
        assertThat(auditEventRepository.findByIdAndCompanyId(eventB.getId(), companyB)).isPresent();

        // Without company context or PLATFORM_ADMIN scope, zero audit events are readable
        jdbcTemplate.queryForObject("SELECT set_config('app.current_company_id', '', true)", String.class);
        Integer visibleWithoutScope = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM audit_events WHERE id IN (?, ?)",
                Integer.class,
                eventA.getId(),
                eventB.getId()
        );
        assertThat(visibleWithoutScope).isZero();

        // RLS (no UPDATE/DELETE policies) blocks mutation/deletion with 0 affected rows,
        // and the PostgreSQL immutability trigger is installed and enabled as second layer.
        jdbcTemplate.queryForObject("SELECT set_config('app.rls_scope', 'PLATFORM_ADMIN', true)", String.class);
        assertThat(jdbcTemplate.update(
                "UPDATE audit_events SET action = 'TAMPERED' WHERE id = ?", eventA.getId()
        )).isZero();
        assertThat(jdbcTemplate.update(
                "DELETE FROM audit_events WHERE id = ?", eventA.getId()
        )).isZero();

        String preservedAction = jdbcTemplate.queryForObject(
                "SELECT action FROM audit_events WHERE id = ?", String.class, eventA.getId()
        );
        assertThat(preservedAction).isEqualTo("TEST_AUDIT_ACTION_A");

        Integer enabledTriggerCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM pg_trigger t JOIN pg_class c ON c.oid = t.tgrelid "
                        + "WHERE c.relname = 'audit_events' AND t.tgname = 'trg_audit_events_immutable' AND t.tgenabled = 'O'",
                Integer.class
        );
        assertThat(enabledTriggerCount).isEqualTo(1);

        // JPA AppendOnlyEntity also rejects entity deletion at the ORM layer
        AuditEventEntity loadedA = auditEventRepository.findById(eventA.getId()).orElseThrow();
        assertThatThrownBy(() -> {
            auditEventRepository.delete(loadedA);
            entityManager.flush();
        }).hasCauseInstanceOf(IllegalStateException.class);
    }
}
