package com.company.inventory.organization.application;

import java.util.List;

/**
 * Branch hierarchy node with its authorized child warehouses.
 */
public record OrganizationHierarchyBranchView(
        BranchView branch,
        List<WarehouseView> warehouses
) {
}

