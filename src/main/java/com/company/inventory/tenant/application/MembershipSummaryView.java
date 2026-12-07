package com.company.inventory.tenant.application;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

public record MembershipSummaryView(
        UUID membershipId,
        UUID companyId,
        String companyCode,
        String companyName,
        String companyStatus,
        String membershipStatus,
        Instant joinedAt,
        Set<String> roles
) {
}

