package com.company.inventory.background.application;

import com.company.inventory.common.api.PagedResponse;
import com.company.inventory.common.application.security.AuthenticatedPrincipal;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Read, monitoring, and recovery operations for company and platform background-processing APIs.
 */
public interface BackgroundJobAdminService {

    PagedResponse<BackgroundJobView> listJobs(
            AuthenticatedPrincipal principal,
            String status,
            String jobType,
            Integer page,
            Integer size,
            String sort
    );

    BackgroundJobDetailView getJob(AuthenticatedPrincipal principal, UUID jobId);

    BackgroundJobDetailView retryJob(
            AuthenticatedPrincipal principal,
            UUID jobId,
            String reason,
            String ipAddress
    );

    BackgroundJobDetailView cancelJob(
            AuthenticatedPrincipal principal,
            UUID jobId,
            String reason,
            String ipAddress
    );

    PagedResponse<OutboxEventView> listOutboxEvents(
            AuthenticatedPrincipal principal,
            String status,
            String eventType,
            Integer page,
            Integer size,
            String sort
    );

    BackgroundMonitoringSummaryView getMonitoringSummary(AuthenticatedPrincipal principal);

    PagedResponse<BackgroundJobView> listPlatformJobs(
            AuthenticatedPrincipal principal,
            UUID companyId,
            String status,
            String jobType,
            Integer page,
            Integer size,
            String sort,
            String ipAddress
    );

    BackgroundJobDetailView getPlatformJob(AuthenticatedPrincipal principal, UUID jobId, String ipAddress);

    PagedResponse<OutboxEventView> listPlatformOutboxEvents(
            AuthenticatedPrincipal principal,
            UUID companyId,
            String status,
            String eventType,
            Integer page,
            Integer size,
            String sort,
            String ipAddress
    );

    BackgroundMonitoringSummaryView getPlatformMonitoringSummary(
            AuthenticatedPrincipal principal,
            UUID companyId,
            String ipAddress
    );

    record BackgroundJobView(
            UUID id,
            UUID companyId,
            String jobType,
            String status,
            int priority,
            Instant scheduledAt,
            int attemptCount,
            int maxAttempts,
            String lastError,
            String idempotencyKey,
            Instant createdAt,
            Instant startedAt,
            Instant completedAt
    ) {
    }

    record BackgroundJobExecutionView(
            UUID id,
            int attemptNumber,
            String outcome,
            String errorMessage,
            String workerId,
            Instant startedAt,
            Instant finishedAt,
            long durationMs
    ) {
    }

    record BackgroundJobDetailView(
            BackgroundJobView job,
            List<BackgroundJobExecutionView> executions
    ) {
    }

    record OutboxEventView(
            UUID id,
            UUID companyId,
            String aggregateType,
            UUID aggregateId,
            String eventType,
            String status,
            int attemptCount,
            Instant nextAttemptAt,
            Instant processedAt,
            String lastError,
            Instant lockedAt,
            Instant createdAt
    ) {
    }

    record BackgroundMonitoringSummaryView(
            UUID companyId,
            long pendingJobs,
            long scheduledJobs,
            long processingJobs,
            long retryPendingJobs,
            long completedJobs,
            long failedJobs,
            long cancelledJobs,
            long totalJobRetries,
            Instant oldestPendingJobAt,
            long oldestPendingJobAgeSeconds,
            long longRunningProcessingJobs,
            long pendingOutboxEvents,
            long processingOutboxEvents,
            long processedOutboxEvents,
            long failedOutboxEvents,
            long stuckProcessingOutboxEvents,
            Instant oldestPendingOutboxAt,
            long outboxDelaySeconds,
            boolean schedulingEnabled,
            boolean outboxWorkerEnabled,
            boolean jobWorkerEnabled,
            String outboxWorkerId,
            String jobWorkerId
    ) {
    }
}
