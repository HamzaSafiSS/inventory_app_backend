package com.company.inventory.common.application.idempotency;

/**
 * Result of executing an idempotent operation, indicating whether the payload came
 * from a stored replay or fresh execution.
 */
public record IdempotencyResult<T>(
        boolean replayed,
        int httpStatus,
        T payload
) {
}

