package com.company.inventory.tenant.application;

import java.util.List;
import java.util.Set;
import java.util.UUID;

public interface RolePermissionService {

    List<RoleView> listAccessibleCompanyRoles(UUID companyId);

    RoleView createCompanyRole(
            UUID companyId,
            CreateRoleCommand command,
            UUID actorUserId,
            Set<String> actorPermissions,
            String ipAddress
    );

    List<PermissionView> listCompanyPermissions();

    List<PermissionView> listAllPermissionsForPlatform();
}

