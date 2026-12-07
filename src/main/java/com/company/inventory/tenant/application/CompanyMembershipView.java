package com.company.inventory.tenant.application;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

public record CompanyMembershipView(
        UUID membershipId,
        UUID userId,
        UUID companyId,
        String status,
        Instant joinedAt,
        Instant deactivatedAt,
        Set<String> roles
) {
}

