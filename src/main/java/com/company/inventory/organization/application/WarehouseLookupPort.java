package com.company.inventory.organization.application;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Public cross-module lookup contract for company warehouses.
 * Allows inventory, procurement, order, and fulfillment modules to validate warehouse ownership
 * and active status without bypassing {@code organization} module boundaries.
 */
public interface WarehouseLookupPort {

    Optional<WarehouseSummary> findWarehouse(UUID companyId, UUID warehouseId);

    WarehouseSummary requireWarehouse(UUID companyId, UUID warehouseId);

    WarehouseSummary requireActiveWarehouse(UUID companyId, UUID warehouseId);

    List<WarehouseSummary> listActiveWarehouses(UUID companyId);

    record WarehouseSummary(
            UUID warehouseId,
            UUID companyId,
            UUID branchId,
            String warehouseCode,
            String warehouseName,
            String status
    ) {
    }
}

