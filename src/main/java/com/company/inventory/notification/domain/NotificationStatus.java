package com.company.inventory.notification.domain;

/**
 * Notification lifecycle states. In-app notifications become {@code DELIVERED} immediately;
 * email notifications remain {@code PENDING} until the channel confirms acceptance.
 */
public enum NotificationStatus {
    PENDING,
    PROCESSING,
    SENT,
    DELIVERED,
    FAILED,
    READ,
    CANCELLED
}
