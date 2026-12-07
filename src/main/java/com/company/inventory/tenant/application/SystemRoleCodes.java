package com.company.inventory.tenant.application;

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
}

