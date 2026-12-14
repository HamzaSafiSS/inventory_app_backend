package com.company.inventory.background.infrastructure;

import com.company.inventory.background.domain.OutboxEventStatus;
import com.company.inventory.common.domain.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * Transactional outbox record persisted in {@code outbox_events} within the same
 * ACID database transaction as the associated domain mutation.
 */
@Entity
@Table(name = "outbox_events")
public class OutboxEventEntity extends BaseEntity {

    @Column(name = "company_id", updatable = false)
    private UUID companyId;

    @Column(name = "aggregate_type", nullable = false, length = 100, updatable = false)
    private String aggregateType;

    @Column(name = "aggregate_id", nullable = false, updatable = false)
    private UUID aggregateId;

    @Column(name = "event_type", nullable = false, length = 120, updatable = false)
    private String eventType;

    @Column(name = "payload", nullable = false, columnDefinition = "TEXT", updatable = false)
    private String payload;

    @Column(name = "correlation_id", length = 64, updatable = false)
    private String correlationId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private OutboxEventStatus status;

    @Column(name = "attempt_count", nullable = false)
    private int attemptCount;

    @Column(name = "next_attempt_at", nullable = false)
    private Instant nextAttemptAt;

    @Column(name = "processed_at")
    private Instant processedAt;

    @Column(name = "last_error", columnDefinition = "TEXT")
    private String lastError;

    @Column(name = "locked_at")
    private Instant lockedAt;

    @Column(name = "locked_by", length = 100)
    private String lockedBy;

    protected OutboxEventEntity() {
    }

    OutboxEventEntity(
            UUID companyId,
            String aggregateType,
            UUID aggregateId,
            String eventType,
            String payload,
            String correlationId,
            Instant nextAttemptAt
    ) {
        this.companyId = companyId;
        this.aggregateType = aggregateType;
        this.aggregateId = aggregateId;
        this.eventType = eventType;
        this.payload = payload;
        this.correlationId = correlationId;
        this.status = OutboxEventStatus.PENDING;
        this.attemptCount = 0;
        this.nextAttemptAt = nextAttemptAt;
    }

    public UUID getCompanyId() {
        return companyId;
    }

    public String getAggregateType() {
        return aggregateType;
    }

    public UUID getAggregateId() {
        return aggregateId;
    }

    public String getEventType() {
        return eventType;
    }

    public String getPayload() {
        return payload;
    }

    public String getCorrelationId() {
        return correlationId;
    }

    public OutboxEventStatus getStatus() {
        return status;
    }

    public int getAttemptCount() {
        return attemptCount;
    }

    public Instant getNextAttemptAt() {
        return nextAttemptAt;
    }

    public Instant getProcessedAt() {
        return processedAt;
    }

    public String getLastError() {
        return lastError;
    }

    public Instant getLockedAt() {
        return lockedAt;
    }

    public String getLockedBy() {
        return lockedBy;
    }

    public void beginProcessing(String workerId, Instant now) {
        this.status = OutboxEventStatus.PROCESSING;
        this.attemptCount = this.attemptCount + 1;
        this.lockedAt = now;
        this.lockedBy = workerId;
    }

    public void markProcessed(Instant now) {
        this.status = OutboxEventStatus.PROCESSED;
        this.processedAt = now;
        this.lockedAt = null;
        this.lockedBy = null;
        this.lastError = null;
    }

    public void recordFailure(String error, boolean exhausted, Instant nextAttemptAt, Instant now) {
        this.status = exhausted ? OutboxEventStatus.FAILED : OutboxEventStatus.PENDING;
        this.lastError = truncate(error);
        this.lockedAt = null;
        this.lockedBy = null;
        this.nextAttemptAt = nextAttemptAt != null ? nextAttemptAt : now;
        if (exhausted) {
            this.processedAt = now;
        }
    }

    private static String truncate(String value) {
        if (value == null) {
            return null;
        }
        return value.length() <= 2000 ? value : value.substring(0, 2000);
    }
}

