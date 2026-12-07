package com.company.inventory.organization.application;

import jakarta.validation.constraints.NotBlank;

import java.util.UUID;

public record LocationAssignmentSpec(
        @NotBlank(message = "assignmentType is required")
        String assignmentType,
        UUID branchId,
        UUID warehouseId
) {
}

