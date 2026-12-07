package com.company.inventory.organization.application;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CreateBranchCommand(
        @NotBlank(message = "Branch code is required")
        @Size(max = 50)
        String branchCode,

        @NotBlank(message = "Branch name is required")
        @Size(max = 150)
        String branchName,

        String address,
        @Size(max = 32) String phoneNumber
) {
}

