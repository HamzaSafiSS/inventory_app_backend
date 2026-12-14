package com.company.inventory.background.application;

import java.time.Instant;
import java.util.UUID;

/**
 * Request to enqueue an asynchronous background job. Callers may supply an idempotency key so
 * repeated enqueue attempts inside the same company do not create duplicate jobs.
 */
public record BackgroundJobRequest(
        UUID companyId,
        String jobType,
        Object payload,
        int priority,
        Instant scheduledAt,
        String idempotencyKey,
        Integer maxAttempts
) {
    public BackgroundJobRequest {
        if (jobType == null || jobType.isBlank()) {
            throw new IllegalArgumentException("jobType must not be blank");
        }
        if (priority < 0) {
            throw new IllegalArgumentException("priority must not be negative");
        }
    }
}
