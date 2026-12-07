package com.company.inventory.organization.application;

import java.time.Instant;
import java.util.UUID;

public record WarehouseView(
        UUID id,
        UUID companyId,
        UUID branchId,
        String warehouseCode,
        String warehouseName,
        String address,
        String status,
        Instant createdAt
) {
}

