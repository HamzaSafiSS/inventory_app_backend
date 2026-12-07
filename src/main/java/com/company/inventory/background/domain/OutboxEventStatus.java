package com.company.inventory.background.domain;

/**
 * Lifecycle states of a transactional outbox event pending asynchronous processing.
 */
public enum OutboxEventStatus {
    PENDING,
    PROCESSING,
    PROCESSED,
    FAILED
}

