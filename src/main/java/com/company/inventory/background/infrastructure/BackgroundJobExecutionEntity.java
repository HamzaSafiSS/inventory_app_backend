package com.company.inventory.background.infrastructure;

import com.company.inventory.background.domain.BackgroundJobExecutionOutcome;
import com.company.inventory.common.domain.AppendOnlyEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * Immutable record of one background-job execution attempt.
 */
@Entity
@Table(name = "background_job_executions")
public class BackgroundJobExecutionEntity extends AppendOnlyEntity {

    @Column(name = "company_id", updatable = false)
    private UUID companyId;

    @Column(name = "job_id", nullable = false, updatable = false)
    private UUID jobId;

    @Column(name = "attempt_number", nullable = false, updatable = false)
    private int attemptNumber;

    @Enumerated(EnumType.STRING)
    @Column(name = "outcome", nullable = false, length = 20, updatable = false)
    private BackgroundJobExecutionOutcome outcome;

    @Column(name = "error_message", columnDefinition = "TEXT", updatable = false)
    private String errorMessage;

    @Column(name = "worker_id", length = 100, updatable = false)
    private String workerId;

    @Column(name = "started_at", nullable = false, updatable = false)
    private Instant startedAt;

    @Column(name = "finished_at", nullable = false, updatable = false)
    private Instant finishedAt;

    @Column(name = "duration_ms", nullable = false, updatable = false)
    private long durationMs;

    protected BackgroundJobExecutionEntity() {
    }

    public BackgroundJobExecutionEntity(
            UUID companyId,
            UUID jobId,
            int attemptNumber,
            BackgroundJobExecutionOutcome outcome,
            String errorMessage,
            String workerId,
            Instant startedAt,
            Instant finishedAt
    ) {
        this.companyId = companyId;
        this.jobId = jobId;
        this.attemptNumber = attemptNumber;
        this.outcome = outcome;
        this.errorMessage = errorMessage;
        this.workerId = workerId;
        this.startedAt = startedAt;
        this.finishedAt = finishedAt;
        this.durationMs = Math.max(0, java.time.Duration.between(startedAt, finishedAt).toMillis());
    }

    public UUID getCompanyId() {
        return companyId;
    }

    public UUID getJobId() {
        return jobId;
    }

    public int getAttemptNumber() {
        return attemptNumber;
    }

    public BackgroundJobExecutionOutcome getOutcome() {
        return outcome;
    }

    public String getErrorMessage() {
        return errorMessage;
    }

    public String getWorkerId() {
        return workerId;
    }

    public Instant getStartedAt() {
        return startedAt;
    }

    public Instant getFinishedAt() {
        return finishedAt;
    }

    public long getDurationMs() {
        return durationMs;
    }
}
