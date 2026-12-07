package com.company.inventory.organization.application;

import jakarta.validation.constraints.Size;

public record UpdateWarehouseCommand(
        @Size(max = 150) String warehouseName,
        String address,
        String status
) {
}

