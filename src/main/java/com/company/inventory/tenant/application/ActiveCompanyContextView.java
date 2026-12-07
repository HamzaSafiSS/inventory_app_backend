package com.company.inventory.tenant.application;

import java.util.Set;
import java.util.UUID;

public record ActiveCompanyContextView(
        UUID companyId,
        String companyCode,
        String companyName,
        UUID membershipId,
        Set<String> roles,
        Set<String> permissions,
        boolean companyWideLocationAccess,
        Set<UUID> allowedBranchIds,
        Set<UUID> allowedWarehouseIds
) {
}

