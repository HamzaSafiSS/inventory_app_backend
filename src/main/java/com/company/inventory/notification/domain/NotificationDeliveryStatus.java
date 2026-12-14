package com.company.inventory.notification.domain;

/**
 * Outcome of a single channel delivery attempt.
 */
public enum NotificationDeliveryStatus {
    PENDING,
    SENT,
    FAILED
}
