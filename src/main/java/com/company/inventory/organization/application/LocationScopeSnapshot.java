package com.company.inventory.organization.application;

import java.util.Set;
import java.util.UUID;

public record LocationScopeSnapshot(
        boolean companyWideAccess,
        Set<UUID> allowedBranchIds,
        Set<UUID> allowedWarehouseIds
) {
}

