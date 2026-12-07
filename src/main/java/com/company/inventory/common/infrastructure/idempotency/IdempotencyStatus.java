package com.company.inventory.common.infrastructure.idempotency;

/**
 * Processing lifecycle state of a persisted idempotency record.
 */
public enum IdempotencyStatus {
    IN_PROGRESS,
    COMPLETED,
    FAILED
}

