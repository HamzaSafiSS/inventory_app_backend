package com.company.inventory.identity.infrastructure;

import com.company.inventory.common.application.security.AuthenticatedPrincipal;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class AuthorizationGuardTest {

    private final AuthorizationGuard guard = new AuthorizationGuard();

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void enforcesCompanyPermissionLocationScopeAndBoundaryIsolation() {
        UUID companyId = UUID.randomUUID();
        UUID branch1 = UUID.randomUUID();
        UUID branch2 = UUID.randomUUID();
        UUID wh1 = UUID.randomUUID();
        UUID wh2 = UUID.randomUUID();

        AuthenticatedPrincipal manager = new AuthenticatedPrincipal(
                UUID.randomUUID(),
                "mgr@acme.et",
                "Manager",
                "INTERNAL_USER",
                UUID.randomUUID(),
                companyId,
                UUID.randomUUID(),
                Set.of("BRANCH_WAREHOUSE_MANAGER"),
                Set.of("WAREHOUSE_VIEW", "INVENTORY_ADJUST"),
                Set.of(branch1),
                Set.of(wh1),
                false
        );
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(manager, null, List.of())
        );

        assertThat(guard.hasCompanyPermission("WAREHOUSE_VIEW")).isTrue();
        assertThat(guard.hasCompanyPermission("USER_MANAGE")).isFalse();
        assertThat(guard.hasPlatformPermission("PLATFORM_COMPANY_VIEW")).isFalse();
        assertThat(guard.isCustomerPortal()).isFalse();
        assertThat(guard.canAccessBranch(branch1)).isTrue();
        assertThat(guard.canAccessBranch(branch2)).isFalse();
        assertThat(guard.canAccessWarehouse(wh1)).isTrue();
        assertThat(guard.canAccessWarehouse(wh2)).isFalse();
    }

    @Test
    void isolatesCustomerPortalAndSuperAdminFromOrdinaryCompanyChecks() {
        UUID wh1 = UUID.randomUUID();

        AuthenticatedPrincipal customer = new AuthenticatedPrincipal(
                UUID.randomUUID(), "cust@mail.et", "Cust", "CUSTOMER_PORTAL",
                UUID.randomUUID(), null, null, Set.of("CUSTOMER"), Set.of(), Set.of(), Set.of(), false
        );
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(customer, null, List.of())
        );

        assertThat(guard.isCustomerPortal()).isTrue();
        assertThat(guard.isInternalOrPlatform()).isFalse();
        assertThat(guard.hasCompanyPermission("WAREHOUSE_VIEW")).isFalse();
        assertThat(guard.hasPlatformPermission("PLATFORM_COMPANY_VIEW")).isFalse();
        assertThat(guard.canAccessWarehouse(wh1)).isFalse();

        AuthenticatedPrincipal superAdmin = new AuthenticatedPrincipal(
                UUID.randomUUID(), "root@platform.et", "Root", "SUPER_ADMIN",
                UUID.randomUUID(), null, null, Set.of("SUPER_ADMINISTRATOR"),
                Set.of("PLATFORM_COMPANY_CREATE", "PLATFORM_SUPPORT_ACCESS"),
                Set.of(), Set.of(), false
        );
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(superAdmin, null, List.of())
        );

        assertThat(guard.hasPlatformPermission("PLATFORM_COMPANY_CREATE")).isTrue();
        assertThat(guard.hasCompanyPermission("WAREHOUSE_VIEW")).isFalse();
        assertThat(guard.isCustomerPortal()).isFalse();
    }

    @Test
    void separatesInventoryBalanceAndStockInAccessFromCostingVisibility() {
        UUID companyId = UUID.randomUUID();
        UUID wh1 = UUID.randomUUID();

        AuthenticatedPrincipal cashier = new AuthenticatedPrincipal(
                UUID.randomUUID(), "cashier@acme.et", "Cashier", "INTERNAL_USER",
                UUID.randomUUID(), companyId, UUID.randomUUID(),
                Set.of("SALES_STAFF_CASHIER"), Set.of("INVENTORY_VIEW", "ORDER_CREATE"),
                Set.of(), Set.of(), true
        );
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(cashier, null, List.of())
        );

        assertThat(guard.hasCompanyPermission("INVENTORY_VIEW")).isTrue();
        assertThat(guard.hasCompanyPermission("INVENTORY_STOCK_IN")).isFalse();
        assertThat(guard.hasCompanyPermission("INVENTORY_COST_VIEW")).isFalse();
        assertThat(cashier.hasPermission("INVENTORY_COST_VIEW")).isFalse();

        AuthenticatedPrincipal warehouseStaff = new AuthenticatedPrincipal(
                UUID.randomUUID(), "wh@acme.et", "Staff", "INTERNAL_USER",
                UUID.randomUUID(), companyId, UUID.randomUUID(),
                Set.of("WAREHOUSE_STAFF"), Set.of("INVENTORY_VIEW", "INVENTORY_STOCK_IN"),
                Set.of(), Set.of(wh1), false
        );
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(warehouseStaff, null, List.of())
        );

        assertThat(guard.hasCompanyPermission("INVENTORY_COST_VIEW")).isFalse();
        assertThat(guard.hasCompanyPermission("INVENTORY_STOCK_IN")).isTrue();
        assertThat(guard.hasCompanyPermission("INVENTORY_ADJUST")).isFalse();

        AuthenticatedPrincipal manager = new AuthenticatedPrincipal(
                UUID.randomUUID(), "mgr@acme.et", "Manager", "INTERNAL_USER",
                UUID.randomUUID(), companyId, UUID.randomUUID(),
                Set.of("BRANCH_WAREHOUSE_MANAGER"), Set.of("INVENTORY_VIEW", "INVENTORY_COST_VIEW", "INVENTORY_STOCK_IN"),
                Set.of(), Set.of(wh1), false
        );
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(manager, null, List.of())
        );

        assertThat(guard.hasCompanyPermission("INVENTORY_COST_VIEW")).isTrue();
        assertThat(guard.hasCompanyPermission("INVENTORY_STOCK_IN")).isTrue();
        assertThat(guard.canAccessWarehouse(wh1)).isTrue();
    }

    @Test
    void restrictsCompanyCreationAuthorizationToRegisteredInternalCompanyOwners() {
        AuthenticatedPrincipal registeredOwner = new AuthenticatedPrincipal(
                UUID.randomUUID(), "owner@acme.et", "Owner", "INTERNAL_USER",
                UUID.randomUUID(), null, null, Set.of(), Set.of(), Set.of(), Set.of(), false, true
        );
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(registeredOwner, null, List.of())
        );
        assertThat(guard.isRegisteredCompanyOwner()).isTrue();

        AuthenticatedPrincipal invitedEmployee = new AuthenticatedPrincipal(
                UUID.randomUUID(), "staff@acme.et", "Staff", "INTERNAL_USER",
                UUID.randomUUID(), null, null, Set.of(), Set.of(), Set.of(), Set.of(), false, false
        );
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(invitedEmployee, null, List.of())
        );
        assertThat(guard.isRegisteredCompanyOwner()).isFalse();

        AuthenticatedPrincipal superAdmin = new AuthenticatedPrincipal(
                UUID.randomUUID(), "root@platform.et", "Root", "SUPER_ADMIN",
                UUID.randomUUID(), null, null, Set.of("SUPER_ADMINISTRATOR"),
                Set.of("PLATFORM_COMPANY_CREATE"), Set.of(), Set.of(), false, true
        );
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(superAdmin, null, List.of())
        );
        assertThat(guard.isRegisteredCompanyOwner()).isFalse();

        AuthenticatedPrincipal customer = new AuthenticatedPrincipal(
                UUID.randomUUID(), "cust@mail.et", "Cust", "CUSTOMER_PORTAL",
                UUID.randomUUID(), null, null, Set.of("CUSTOMER"),
                Set.of(), Set.of(), Set.of(), false, true
        );
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(customer, null, List.of())
        );
        assertThat(guard.isRegisteredCompanyOwner()).isFalse();
    }
}

