package com.company.inventory.organization.application;

import java.time.Instant;
import java.util.UUID;

public record LocationAssignmentView(
        UUID id,
        UUID companyId,
        UUID membershipId,
        UUID branchId,
        UUID warehouseId,
        String assignmentType,
        Instant createdAt
) {
}

