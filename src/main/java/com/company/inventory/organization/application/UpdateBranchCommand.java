package com.company.inventory.organization.application;

import jakarta.validation.constraints.Size;

public record UpdateBranchCommand(
        @Size(max = 150) String branchName,
        String address,
        @Size(max = 32) String phoneNumber,
        String status
) {
}

