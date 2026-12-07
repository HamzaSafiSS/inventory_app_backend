package com.company.inventory.tenant.application;

import java.util.UUID;

public record PermissionView(
        UUID id,
        String permissionCode,
        String permissionName,
        String description,
        String moduleName,
        String permissionScope
) {
}

