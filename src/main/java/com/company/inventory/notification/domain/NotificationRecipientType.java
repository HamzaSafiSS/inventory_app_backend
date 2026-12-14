package com.company.inventory.notification.domain;

/**
 * Notification audience. Internal users resolve through memberships; portal customers resolve
 * through linked customer records owned by the same company.
 */
public enum NotificationRecipientType {
    INTERNAL_USER,
    CUSTOMER
}
