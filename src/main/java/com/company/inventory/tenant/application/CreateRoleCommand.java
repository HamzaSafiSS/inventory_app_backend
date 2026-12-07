package com.company.inventory.tenant.application;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.util.Set;

public record CreateRoleCommand(
        @NotBlank(message = "Role code is required")
        @Size(max = 80, message = "Role code must not exceed 80 characters")
        String roleCode,

        @NotBlank(message = "Role name is required")
        @Size(max = 120, message = "Role name must not exceed 120 characters")
        String roleName,

        String description,

        @NotEmpty(message = "At least one permission code is required")
        Set<String> permissionCodes
) {
}

