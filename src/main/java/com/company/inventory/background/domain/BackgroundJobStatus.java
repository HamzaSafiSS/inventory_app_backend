package com.company.inventory.background.domain;

/**
 * Lifecycle states of an asynchronous background job.
 */
public enum BackgroundJobStatus {
    PENDING,
    SCHEDULED,
    PROCESSING,
    COMPLETED,
    RETRY_PENDING,
    FAILED,
    CANCELLED
}
