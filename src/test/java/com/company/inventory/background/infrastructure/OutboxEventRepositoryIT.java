package com.company.inventory.background.infrastructure;

import com.company.inventory.background.domain.OutboxEventStatus;
import com.company.inventory.testing.PostgresRepositoryTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@PostgresRepositoryTest
class OutboxEventRepositoryIT {

    @Autowired
    private OutboxEventRepository repository;

    @Test
    void persistsAndQueriesOutboxEventWithAuditingAndVersion() {
        UUID companyId = UUID.randomUUID();
        UUID aggregateId = UUID.randomUUID();
        OutboxEventEntity entity = new OutboxEventEntity(
                companyId,
                "PurchaseOrder",
                aggregateId,
                "PurchaseOrderApproved",
                "{\"poNumber\":\"PO-1\"}",
                "corr-repo-1",
                Instant.now()
        );

        OutboxEventEntity saved = repository.saveAndFlush(entity);
        assertThat(saved.getId()).isNotNull();
        assertThat(saved.getCreatedAt()).isNotNull();
        assertThat(saved.getUpdatedAt()).isNotNull();
        assertThat(saved.getVersion()).isZero();
        assertThat(saved.getStatus()).isEqualTo(OutboxEventStatus.PENDING);
        assertThat(saved.getAttemptCount()).isZero();
    }
}

