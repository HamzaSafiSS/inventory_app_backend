package com.company.inventory.background.application;

import java.util.UUID;

/**
 * Immutable committed outbox event handed to an {@link OutboxEventHandler}.
 * The payload is the serialized JSON produced inside the originating business transaction.
 */
public record OutboxEventMessage(
        UUID id,
        UUID companyId,
        String aggregateType,
        UUID aggregateId,
        String eventType,
        String payload,
        String correlationId
) {
}
