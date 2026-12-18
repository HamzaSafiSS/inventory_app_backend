package com.company.inventory.common.application.security;

import java.util.Set;
import java.util.UUID;

/**
 * Authenticated principal model exposed through {@code common} without coupling
 * {@code common} to {@code identity}, {@code tenant}, or {@code customer}.
 */
public record AuthenticatedPrincipal(
        UUID principalId,
        String email,
        String fullName,
        String actorType,
        UUID sessionId,
        UUID activeCompanyId,
        UUID membershipId,
        Set<String> roles,
        Set<String> permissions,
        Set<UUID> allowedBranchIds,
        Set<UUID> allowedWarehouseIds,
        boolean companyWideLocationAccess,
        boolean companyOwner
) {
    public AuthenticatedPrincipal {
        roles = roles == null ? Set.of() : Set.copyOf(roles);
        permissions = permissions == null ? Set.of() : Set.copyOf(permissions);
        allowedBranchIds = allowedBranchIds == null ? Set.of() : Set.copyOf(allowedBranchIds);
        allowedWarehouseIds = allowedWarehouseIds == null ? Set.of() : Set.copyOf(allowedWarehouseIds);
    }

    public AuthenticatedPrincipal(
            UUID principalId,
            String email,
            String fullName,
            String actorType,
            UUID sessionId,
            UUID activeCompanyId,
            UUID membershipId,
            Set<String> roles,
            Set<String> permissions,
            Set<UUID> allowedBranchIds,
            Set<UUID> allowedWarehouseIds,
            boolean companyWideLocationAccess
    ) {
        this(
                principalId,
                email,
                fullName,
                actorType,
                sessionId,
                activeCompanyId,
                membershipId,
                roles,
                permissions,
                allowedBranchIds,
                allowedWarehouseIds,
                companyWideLocationAccess,
                false
        );
    }

    public boolean hasPermission(String permission) {
        return permission != null && permissions.contains(permission);
    }
}

