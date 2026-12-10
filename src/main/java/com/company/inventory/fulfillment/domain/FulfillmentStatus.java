package com.company.inventory.fulfillment.domain;

public enum FulfillmentStatus {
    PENDING,
    PICKING,
    PICKED,
    PACKING,
    PACKED,
    READY_FOR_DISPATCH,
    DISPATCHED,
    FAILED,
    CANCELLED
}

