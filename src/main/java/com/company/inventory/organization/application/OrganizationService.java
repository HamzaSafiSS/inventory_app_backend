package com.company.inventory.organization.application;

import com.company.inventory.common.application.security.AuthenticatedPrincipal;

import java.util.List;
import java.util.UUID;

public interface OrganizationService {

    List<BranchView> listBranches(AuthenticatedPrincipal principal);

    BranchView createBranch(AuthenticatedPrincipal principal, CreateBranchCommand command, String ipAddress);

    BranchView getBranch(AuthenticatedPrincipal principal, UUID branchId);

    BranchView updateBranch(AuthenticatedPrincipal principal, UUID branchId, UpdateBranchCommand command, String ipAddress);

    List<WarehouseView> listWarehouses(AuthenticatedPrincipal principal, UUID branchIdFilter);

    WarehouseView createWarehouse(AuthenticatedPrincipal principal, CreateWarehouseCommand command, String ipAddress);

    WarehouseView getWarehouse(AuthenticatedPrincipal principal, UUID warehouseId);

    WarehouseView updateWarehouse(AuthenticatedPrincipal principal, UUID warehouseId, UpdateWarehouseCommand command, String ipAddress);

    List<LocationAssignmentView> listLocationAssignments(AuthenticatedPrincipal principal, UUID membershipIdFilter);

    LocationAssignmentView createLocationAssignment(
            AuthenticatedPrincipal principal,
            CreateLocationAssignmentCommand command,
            String ipAddress
    );

    void deleteLocationAssignment(AuthenticatedPrincipal principal, UUID assignmentId, String ipAddress);

    List<OrganizationHierarchyBranchView> getHierarchy(AuthenticatedPrincipal principal);
}

