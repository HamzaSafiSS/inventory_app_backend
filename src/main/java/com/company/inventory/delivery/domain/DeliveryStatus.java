package com.company.inventory.delivery.domain;

public enum DeliveryStatus {
    PENDING,
    ASSIGNED,
    READY_FOR_DELIVERY,
    IN_TRANSIT,
    OUT_FOR_DELIVERY,
    ATTEMPTED,
    DELIVERED,
    FAILED,
    RETURNED_TO_SENDER
}

