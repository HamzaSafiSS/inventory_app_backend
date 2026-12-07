package com.company.inventory.common.infrastructure.idempotency;

import com.company.inventory.testing.PostgresRepositoryTest;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@PostgresRepositoryTest
class IdempotencyRecordRepositoryIT {

    @Autowired
    private IdempotencyRecordRepository repository;

    @Autowired
    private EntityManager entityManager;

    @Test
    void persistsAuditedVersionedRecordAndEnforcesUniqueConstraint() {
        UUID companyId = UUID.randomUUID();
        IdempotencyRecordEntity record = new IdempotencyRecordEntity(
                companyId.toString(),
                companyId,
                "CONFIRM_ORDER",
                "idem-key-" + UUID.randomUUID(),
                "hash-abc",
                Instant.now().plusSeconds(3600)
        );

        IdempotencyRecordEntity saved = repository.saveAndFlush(record);
        assertThat(saved.getId()).isNotNull();
        assertThat(saved.getCreatedAt()).isNotNull();
        assertThat(saved.getUpdatedAt()).isNotNull();
        assertThat(saved.getVersion()).isZero();

        saved.markCompleted(200, "{\"ok\":true}");
        repository.saveAndFlush(saved);
        entityManager.clear();

        IdempotencyRecordEntity reloaded = repository.findById(saved.getId()).orElseThrow();
        assertThat(reloaded.getVersion()).isEqualTo(1L);
        assertThat(reloaded.getStatus()).isEqualTo(IdempotencyStatus.COMPLETED);

        IdempotencyRecordEntity duplicate = new IdempotencyRecordEntity(
                companyId.toString(),
                companyId,
                "CONFIRM_ORDER",
                saved.getIdempotencyKey(),
                "hash-abc",
                Instant.now().plusSeconds(3600)
        );
        assertThatThrownBy(() -> repository.saveAndFlush(duplicate))
                .isInstanceOf(DataIntegrityViolationException.class);
    }
}

