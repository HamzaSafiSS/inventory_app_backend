package com.company.inventory.organization.application;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.util.UUID;

public record CreateLocationAssignmentCommand(
        @NotNull(message = "membershipId is required")
        UUID membershipId,

        @NotBlank(message = "assignmentType is required")
        String assignmentType,

        UUID branchId,
        UUID warehouseId
) {
}

