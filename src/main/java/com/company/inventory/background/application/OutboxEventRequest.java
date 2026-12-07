package com.company.inventory.background.application;

import java.util.Objects;
import java.util.UUID;

/**
 * Immutable event payload submitted to {@link OutboxEventPublisher} within a business transaction.
 */
public record OutboxEventRequest(
        UUID companyId,
        String aggregateType,
        UUID aggregateId,
        String eventType,
        Object payload
) {
    public OutboxEventRequest {
        if (aggregateType == null || aggregateType.isBlank()) {
            throw new IllegalArgumentException("aggregateType must not be blank");
        }
        Objects.requireNonNull(aggregateId, "aggregateId must not be null");
        if (eventType == null || eventType.isBlank()) {
            throw new IllegalArgumentException("eventType must not be blank");
        }
        Objects.requireNonNull(payload, "payload must not be null");
    }
}

