package com.company.inventory.tenant.application;

import java.util.Set;
import java.util.UUID;

public record ResolvedMembershipAuthorization(
        UUID membershipId,
        UUID companyId,
        String companyCode,
        String companyName,
        Set<String> roleCodes,
        Set<String> permissionCodes
) {
}

