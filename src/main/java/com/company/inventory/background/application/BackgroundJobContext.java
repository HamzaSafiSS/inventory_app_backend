package com.company.inventory.background.application;

import java.util.UUID;

/**
 * Execution context supplied to a {@link BackgroundJobHandler}. The worker has already validated
 * and applied the trusted company context for this job.
 */
public record BackgroundJobContext(
        UUID jobId,
        UUID companyId,
        String jobType,
        String payload,
        int attemptNumber,
        int maxAttempts,
        String workerId
) {
}
