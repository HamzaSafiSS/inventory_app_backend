package com.company.inventory.background.application;

import java.util.UUID;

/**
 * Public application interface of the {@code background} module for persisting domain events
 * in the same database transaction as the originating business change.
 */
public interface OutboxEventPublisher {

    UUID publish(OutboxEventRequest request);
}

