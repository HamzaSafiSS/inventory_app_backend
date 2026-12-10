package com.company.inventory.order.domain;

public enum OrderStatus {
    DRAFT,
    PENDING_CONFIRMATION,
    CONFIRMED,
    PROCESSING,
    PARTIALLY_DISPATCHED,
    DISPATCHED,
    DELIVERED,
    CANCELLED,
    EXPIRED
}

