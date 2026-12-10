package com.company.inventory.fulfillment.domain;

public enum PickingTaskStatus {
    PENDING,
    IN_PROGRESS,
    COMPLETED,
    PARTIAL_SHORTAGE,
    FAILED,
    CANCELLED
}

