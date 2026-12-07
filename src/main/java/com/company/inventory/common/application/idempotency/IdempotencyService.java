package com.company.inventory.common.application.idempotency;

import java.util.UUID;
import java.util.function.Supplier;

/**
 * Coordinates idempotent execution for critical mutating operations
 * scoped by tenant/platform, operation identifier, and {@code Idempotency-Key}.
 */
public interface IdempotencyService {

    <T> IdempotencyResult<T> execute(
            UUID companyId,
            String operationKey,
            String idempotencyKey,
            Object requestPayload,
            int successStatus,
            Class<T> responseType,
            Supplier<T> action
    );
}

