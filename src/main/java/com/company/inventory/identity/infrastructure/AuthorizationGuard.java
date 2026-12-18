package com.company.inventory.identity.infrastructure;

import com.company.inventory.common.application.security.AuthenticatedPrincipal;
import com.company.inventory.identity.domain.PrincipalType;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Spring Security SpEL authorization evaluator ({@code @authz}) enforcing deny-by-default
 * principal isolation, active company membership, RBAC permissions, and location scope.
 */
@Component("authz")
public class AuthorizationGuard {

    public boolean hasCompanyPermission(String permission) {
        AuthenticatedPrincipal principal = currentPrincipal();
        return principal != null
                && PrincipalType.INTERNAL_USER.name().equals(principal.actorType())
                && principal.activeCompanyId() != null
                && principal.membershipId() != null
                && principal.permissions().contains(permission);
    }

    public boolean hasAnyCompanyPermission(String... permissions) {
        AuthenticatedPrincipal principal = currentPrincipal();
        if (principal == null
                || !PrincipalType.INTERNAL_USER.name().equals(principal.actorType())
                || principal.activeCompanyId() == null
                || principal.membershipId() == null) {
            return false;
        }
        for (String permission : permissions) {
            if (principal.permissions().contains(permission)) {
                return true;
            }
        }
        return false;
    }

    public boolean hasPlatformPermission(String permission) {
        AuthenticatedPrincipal principal = currentPrincipal();
        return principal != null
                && PrincipalType.SUPER_ADMIN.name().equals(principal.actorType())
                && principal.permissions().contains(permission);
    }

    public boolean isInternalOrPlatform() {
        AuthenticatedPrincipal principal = currentPrincipal();
        return principal != null
                && (PrincipalType.INTERNAL_USER.name().equals(principal.actorType())
                || PrincipalType.SUPER_ADMIN.name().equals(principal.actorType()));
    }

    public boolean isCustomerPortal() {
        AuthenticatedPrincipal principal = currentPrincipal();
        return principal != null && PrincipalType.CUSTOMER_PORTAL.name().equals(principal.actorType());
    }

    public boolean isRegisteredCompanyOwner() {
        AuthenticatedPrincipal principal = currentPrincipal();
        return principal != null
                && PrincipalType.INTERNAL_USER.name().equals(principal.actorType())
                && principal.companyOwner();
    }

    public boolean canAccessWarehouse(UUID warehouseId) {
        AuthenticatedPrincipal principal = currentPrincipal();
        if (principal == null
                || !PrincipalType.INTERNAL_USER.name().equals(principal.actorType())
                || principal.activeCompanyId() == null
                || warehouseId == null) {
            return false;
        }
        return principal.companyWideLocationAccess() || principal.allowedWarehouseIds().contains(warehouseId);
    }

    public boolean canAccessBranch(UUID branchId) {
        AuthenticatedPrincipal principal = currentPrincipal();
        if (principal == null
                || !PrincipalType.INTERNAL_USER.name().equals(principal.actorType())
                || principal.activeCompanyId() == null
                || branchId == null) {
            return false;
        }
        return principal.companyWideLocationAccess() || principal.allowedBranchIds().contains(branchId);
    }

    private AuthenticatedPrincipal currentPrincipal() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()) {
            return null;
        }
        if (authentication.getPrincipal() instanceof AuthenticatedPrincipal principal) {
            return principal;
        }
        return null;
    }
}

