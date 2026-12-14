package com.company.inventory.background.application;

/**
 * SPI implemented by business/notification modules to react to committed outbox events.
 * Implementations must be idempotent because at-least-once delivery is assumed.
 */
public interface OutboxEventHandler {

    boolean supports(String eventType);

    void handle(OutboxEventMessage event);
}
