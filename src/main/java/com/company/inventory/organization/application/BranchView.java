package com.company.inventory.organization.application;

import java.time.Instant;
import java.util.UUID;

public record BranchView(
        UUID id,
        UUID companyId,
        String branchCode,
        String branchName,
        String address,
        String phoneNumber,
        String status,
        Instant createdAt
) {
}

