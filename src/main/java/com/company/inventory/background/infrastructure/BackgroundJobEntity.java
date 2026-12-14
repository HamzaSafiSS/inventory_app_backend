package com.company.inventory.background.infrastructure;

import com.company.inventory.background.domain.BackgroundJobStatus;
import com.company.inventory.common.domain.BaseEntity;
import com.company.inventory.common.exception.BusinessRuleException;
import com.company.inventory.common.exception.ConflictException;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Durable asynchronous task record with safe lifecycle transitions and retry metadata.
 */
@Entity
@Table(name = "background_jobs")
public class BackgroundJobEntity extends BaseEntity {

    @Column(name = "company_id", updatable = false)
    private UUID companyId;

    @Column(name = "job_type", nullable = false, length = 80, updatable = false)
    private String jobType;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private BackgroundJobStatus status;

    @Column(name = "priority", nullable = false)
    private int priority;

    @Column(name = "payload", columnDefinition = "TEXT", updatable = false)
    private String payload;

    @Column(name = "scheduled_at", nullable = false)
    private Instant scheduledAt;

    @Column(name = "attempt_count", nullable = false)
    private int attemptCount;

    @Column(name = "max_attempts", nullable = false)
    private int maxAttempts;

    @Column(name = "last_error", columnDefinition = "TEXT")
    private String lastError;

    @Column(name = "idempotency_key", length = 220, updatable = false)
    private String idempotencyKey;

    @Column(name = "correlation_id", length = 64, updatable = false)
    private String correlationId;

    @Column(name = "locked_at")
    private Instant lockedAt;

    @Column(name = "locked_by", length = 100)
    private String lockedBy;

    @Column(name = "started_at")
    private Instant startedAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    protected BackgroundJobEntity() {
    }

    public BackgroundJobEntity(
            UUID companyId,
            String jobType,
            String payload,
            int priority,
            Instant scheduledAt,
            int maxAttempts,
            String idempotencyKey,
            String correlationId,
            Instant now
    ) {
        this.companyId = companyId;
        this.jobType = Objects.requireNonNull(jobType, "jobType is required");
        this.payload = payload;
        this.priority = priority;
        this.scheduledAt = scheduledAt != null ? scheduledAt : Instant.now();
        this.maxAttempts = maxAttempts;
        this.idempotencyKey = idempotencyKey;
        this.correlationId = correlationId;
        this.attemptCount = 0;
        this.status = this.scheduledAt.isAfter(now) ? BackgroundJobStatus.SCHEDULED : BackgroundJobStatus.PENDING;
    }

    public void beginProcessing(String workerId, Instant now) {
        if (status != BackgroundJobStatus.PENDING
                && status != BackgroundJobStatus.RETRY_PENDING
                && status != BackgroundJobStatus.SCHEDULED) {
            throw new ConflictException("JOB_NOT_CLAIMABLE", "Background job is not claimable in status " + status);
        }
        this.status = BackgroundJobStatus.PROCESSING;
        this.attemptCount = attemptCount + 1;
        this.lockedAt = now;
        this.lockedBy = workerId;
        if (this.startedAt == null) {
            this.startedAt = now;
        }
    }

    public void complete(Instant now) {
        this.status = BackgroundJobStatus.COMPLETED;
        this.lockedAt = null;
        this.lockedBy = null;
        this.completedAt = now;
        this.lastError = null;
    }

    public void recordFailure(String error, boolean exhausted, Instant nextAttemptAt, Instant now) {
        this.lastError = truncate(error);
        this.lockedAt = null;
        this.lockedBy = null;
        if (exhausted) {
            this.status = BackgroundJobStatus.FAILED;
            this.completedAt = now;
        } else {
            this.status = BackgroundJobStatus.RETRY_PENDING;
            this.scheduledAt = nextAttemptAt != null ? nextAttemptAt : now;
        }
    }

    public void retry(Instant now) {
        if (status != BackgroundJobStatus.FAILED) {
            throw new BusinessRuleException("JOB_NOT_RETRYABLE", "Only permanently failed jobs can be retried");
        }
        this.status = BackgroundJobStatus.PENDING;
        this.attemptCount = 0;
        this.scheduledAt = now;
        this.completedAt = null;
        this.lastError = null;
        this.lockedAt = null;
        this.lockedBy = null;
    }

    public void cancel(Instant now) {
        if (status != BackgroundJobStatus.PENDING
                && status != BackgroundJobStatus.SCHEDULED
                && status != BackgroundJobStatus.RETRY_PENDING) {
            throw new BusinessRuleException("JOB_NOT_CANCELLABLE", "Background job is not cancellable in status " + status);
        }
        this.status = BackgroundJobStatus.CANCELLED;
        this.completedAt = now;
        this.lockedAt = null;
        this.lockedBy = null;
    }

    public void recoverAbandoned(Instant now) {
        this.status = attemptCount >= maxAttempts
                ? BackgroundJobStatus.FAILED
                : BackgroundJobStatus.RETRY_PENDING;
        this.scheduledAt = now;
        this.lockedAt = null;
        this.lockedBy = null;
        this.lastError = "Worker lock expired before completion";
        if (this.status == BackgroundJobStatus.FAILED) {
            this.completedAt = now;
        }
    }

    private static String truncate(String value) {
        if (value == null) {
            return null;
        }
        return value.length() <= 2000 ? value : value.substring(0, 2000);
    }

    public UUID getCompanyId() {
        return companyId;
    }

    public String getJobType() {
        return jobType;
    }

    public BackgroundJobStatus getStatus() {
        return status;
    }

    public int getPriority() {
        return priority;
    }

    public String getPayload() {
        return payload;
    }

    public Instant getScheduledAt() {
        return scheduledAt;
    }

    public int getAttemptCount() {
        return attemptCount;
    }

    public int getMaxAttempts() {
        return maxAttempts;
    }

    public String getLastError() {
        return lastError;
    }

    public String getIdempotencyKey() {
        return idempotencyKey;
    }

    public String getCorrelationId() {
        return correlationId;
    }

    public Instant getLockedAt() {
        return lockedAt;
    }

    public String getLockedBy() {
        return lockedBy;
    }

    public Instant getStartedAt() {
        return startedAt;
    }

    public Instant getCompletedAt() {
        return completedAt;
    }
}
