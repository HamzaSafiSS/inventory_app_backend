package com.company.inventory.tenant.application;

import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class SystemRoleCodesTest {

    @Test
    void enforcesRoleHierarchyOrderingAndVisibilityRules() {
        assertThat(SystemRoleCodes.roleHierarchyRank(SystemRoleCodes.SUPER_ADMINISTRATOR))
                .isGreaterThan(SystemRoleCodes.roleHierarchyRank(SystemRoleCodes.COMPANY_OWNER));
        assertThat(SystemRoleCodes.roleHierarchyRank(SystemRoleCodes.COMPANY_OWNER))
                .isGreaterThan(SystemRoleCodes.roleHierarchyRank(SystemRoleCodes.COMPANY_ADMINISTRATOR));
        assertThat(SystemRoleCodes.roleHierarchyRank(SystemRoleCodes.COMPANY_ADMINISTRATOR))
                .isGreaterThan(SystemRoleCodes.roleHierarchyRank(SystemRoleCodes.BRANCH_WAREHOUSE_MANAGER));
        assertThat(SystemRoleCodes.roleHierarchyRank(SystemRoleCodes.BRANCH_WAREHOUSE_MANAGER))
                .isGreaterThan(SystemRoleCodes.roleHierarchyRank(SystemRoleCodes.WAREHOUSE_STAFF));
        assertThat(SystemRoleCodes.roleHierarchyRank(SystemRoleCodes.WAREHOUSE_STAFF))
                .isGreaterThan(SystemRoleCodes.roleHierarchyRank(SystemRoleCodes.CUSTOMER));

        Set<String> ownerRoles = Set.of(SystemRoleCodes.COMPANY_OWNER);
        Set<String> adminRoles = Set.of(SystemRoleCodes.COMPANY_ADMINISTRATOR);
        Set<String> managerRoles = Set.of(SystemRoleCodes.BRANCH_WAREHOUSE_MANAGER);
        Set<String> staffRoles = Set.of(SystemRoleCodes.WAREHOUSE_STAFF);
        Set<String> customRoles = Set.of("INVENTORY_AUDITOR");

        // Company Owner can view/manage all company roles (but not Super Administrator)
        assertThat(SystemRoleCodes.canManageOrViewTargetRoles(ownerRoles, ownerRoles)).isTrue();
        assertThat(SystemRoleCodes.canManageOrViewTargetRoles(ownerRoles, adminRoles)).isTrue();
        assertThat(SystemRoleCodes.canManageOrViewTargetRoles(ownerRoles, managerRoles)).isTrue();
        assertThat(SystemRoleCodes.canManageOrViewTargetRoles(ownerRoles, staffRoles)).isTrue();
        assertThat(SystemRoleCodes.canManageOrViewTargetRoles(ownerRoles, customRoles)).isTrue();
        assertThat(SystemRoleCodes.canManageOrViewTargetRoles(ownerRoles, Set.of(SystemRoleCodes.SUPER_ADMINISTRATOR)))
                .isFalse();

        // Company Administrator can only view/manage roles strictly below COMPANY_ADMINISTRATOR
        assertThat(SystemRoleCodes.canManageOrViewTargetRoles(adminRoles, ownerRoles)).isFalse();
        assertThat(SystemRoleCodes.canManageOrViewTargetRoles(adminRoles, adminRoles)).isFalse();
        assertThat(SystemRoleCodes.canManageOrViewTargetRoles(
                adminRoles, Set.of(SystemRoleCodes.COMPANY_ADMINISTRATOR, SystemRoleCodes.WAREHOUSE_STAFF)))
                .isFalse();
        assertThat(SystemRoleCodes.canManageOrViewTargetRoles(adminRoles, managerRoles)).isTrue();
        assertThat(SystemRoleCodes.canManageOrViewTargetRoles(adminRoles, staffRoles)).isTrue();
        assertThat(SystemRoleCodes.canManageOrViewTargetRoles(adminRoles, Set.of(SystemRoleCodes.SALES_STAFF_CASHIER)))
                .isTrue();
        assertThat(SystemRoleCodes.canManageOrViewTargetRoles(adminRoles, Set.of(SystemRoleCodes.DELIVERY_PERSONNEL)))
                .isTrue();
        assertThat(SystemRoleCodes.canManageOrViewTargetRoles(adminRoles, customRoles)).isTrue();
    }

    @Test
    void computesExcludedRoleCodesForListing() {
        assertThat(SystemRoleCodes.excludedTargetRoleCodesForListing(Set.of(SystemRoleCodes.COMPANY_OWNER)))
                .containsExactly(SystemRoleCodes.SUPER_ADMINISTRATOR);
        assertThat(SystemRoleCodes.shouldExcludeCustomRolesForListing(Set.of(SystemRoleCodes.COMPANY_OWNER)))
                .isFalse();

        assertThat(SystemRoleCodes.excludedTargetRoleCodesForListing(Set.of(SystemRoleCodes.COMPANY_ADMINISTRATOR)))
                .containsExactlyInAnyOrder(
                        SystemRoleCodes.SUPER_ADMINISTRATOR,
                        SystemRoleCodes.COMPANY_OWNER,
                        SystemRoleCodes.COMPANY_ADMINISTRATOR
                );
        assertThat(SystemRoleCodes.shouldExcludeCustomRolesForListing(Set.of(SystemRoleCodes.COMPANY_ADMINISTRATOR)))
                .isFalse();

        assertThat(SystemRoleCodes.shouldExcludeCustomRolesForListing(Set.of(SystemRoleCodes.WAREHOUSE_STAFF)))
                .isTrue();
    }
}

