package com.company.inventory.tenant.application;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * Canonical role codes matching Phase 1, Phase 2.6, Phase 6, and Flyway V4 seeds.
 */
public final class SystemRoleCodes {

    public static final String SUPER_ADMINISTRATOR = "SUPER_ADMINISTRATOR";
    public static final String COMPANY_OWNER = "COMPANY_OWNER";
    public static final String COMPANY_ADMINISTRATOR = "COMPANY_ADMINISTRATOR";
    public static final String BRANCH_WAREHOUSE_MANAGER = "BRANCH_WAREHOUSE_MANAGER";
    public static final String WAREHOUSE_STAFF = "WAREHOUSE_STAFF";
    public static final String SALES_STAFF_CASHIER = "SALES_STAFF_CASHIER";
    public static final String DELIVERY_PERSONNEL = "DELIVERY_PERSONNEL";
    public static final String CUSTOMER = "CUSTOMER";

    private static final int CUSTOM_COMPANY_ROLE_RANK = 20;

    private static final Map<String, Integer> ROLE_HIERARCHY_RANK = Map.of(
            SUPER_ADMINISTRATOR, 100,
            COMPANY_OWNER, 80,
            COMPANY_ADMINISTRATOR, 60,
            BRANCH_WAREHOUSE_MANAGER, 40,
            WAREHOUSE_STAFF, 20,
            SALES_STAFF_CASHIER, 20,
            DELIVERY_PERSONNEL, 20,
            CUSTOMER, 10
    );

    public static final Set<String> COMPANY_WIDE_ADMIN_ROLES = Set.of(
            COMPANY_OWNER,
            COMPANY_ADMINISTRATOR
    );

    public static final Set<String> SYSTEM_ROLE_CODES = Set.of(
            SUPER_ADMINISTRATOR,
            COMPANY_OWNER,
            COMPANY_ADMINISTRATOR,
            BRANCH_WAREHOUSE_MANAGER,
            WAREHOUSE_STAFF,
            SALES_STAFF_CASHIER,
            DELIVERY_PERSONNEL,
            CUSTOMER
    );

    private SystemRoleCodes() {
    }

    public static int roleHierarchyRank(String roleCode) {
        if (roleCode == null || roleCode.isBlank()) {
            return 0;
        }
        return ROLE_HIERARCHY_RANK.getOrDefault(roleCode, CUSTOM_COMPANY_ROLE_RANK);
    }

    public static int highestRoleRank(Collection<String> roleCodes) {
        if (roleCodes == null || roleCodes.isEmpty()) {
            return 0;
        }
        int highest = 0;
        for (String roleCode : roleCodes) {
            highest = Math.max(highest, roleHierarchyRank(roleCode));
        }
        return highest;
    }

    public static boolean isCompanyOwner(Collection<String> roleCodes) {
        return roleCodes != null && roleCodes.contains(COMPANY_OWNER);
    }

    /**
     * Determines whether an actor with {@code actorRoles} can view or manage a company user
     * holding {@code targetRoles}. Company Owners can see all company users; all other roles
     * can only see users strictly below their highest role in the hierarchy.
     */
    public static boolean canManageOrViewTargetRoles(
            Collection<String> actorRoles,
            Collection<String> targetRoles
    ) {
        if (targetRoles != null && targetRoles.contains(SUPER_ADMINISTRATOR)) {
            return false;
        }
        if (isCompanyOwner(actorRoles) || (actorRoles != null && actorRoles.contains(SUPER_ADMINISTRATOR))) {
            return true;
        }
        int actorRank = highestRoleRank(actorRoles);
        int targetRank = highestRoleRank(targetRoles);
        return targetRank < actorRank;
    }

    /**
     * Returns the system role codes that must be excluded from company user/membership listings
     * for an actor holding {@code actorRoles}. Never returns an empty set so JPQL {@code IN}
     * predicates remain valid.
     */
    public static Set<String> excludedTargetRoleCodesForListing(Collection<String> actorRoles) {
        if (isCompanyOwner(actorRoles) || (actorRoles != null && actorRoles.contains(SUPER_ADMINISTRATOR))) {
            return Set.of(SUPER_ADMINISTRATOR);
        }
        int actorRank = highestRoleRank(actorRoles);
        Set<String> excluded = new LinkedHashSet<>();
        for (Map.Entry<String, Integer> entry : ROLE_HIERARCHY_RANK.entrySet()) {
            if (entry.getValue() >= actorRank) {
                excluded.add(entry.getKey());
            }
        }
        return Collections.unmodifiableSet(excluded);
    }

    public static boolean shouldExcludeCustomRolesForListing(Collection<String> actorRoles) {
        if (isCompanyOwner(actorRoles) || (actorRoles != null && actorRoles.contains(SUPER_ADMINISTRATOR))) {
            return false;
        }
        return highestRoleRank(actorRoles) <= CUSTOM_COMPANY_ROLE_RANK;
    }
}

