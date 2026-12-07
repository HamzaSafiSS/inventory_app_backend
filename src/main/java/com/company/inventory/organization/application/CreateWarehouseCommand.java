package com.company.inventory.organization.application;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.UUID;

public record CreateWarehouseCommand(
        @NotNull(message = "branchId is required")
        UUID branchId,

        @NotBlank(message = "Warehouse code is required")
        @Size(max = 50)
        String warehouseCode,

        @NotBlank(message = "Warehouse name is required")
        @Size(max = 150)
        String warehouseName,

        String address
) {
}

