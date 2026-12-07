package com.company.inventory.tenant.application;

import java.util.Set;
import java.util.UUID;

public record RoleView(
        UUID id,
        UUID companyId,
        String roleCode,
        String roleName,
        String description,
        String roleScope,
        boolean systemDefined,
        String status,
        Set<String> permissions
) {
}

