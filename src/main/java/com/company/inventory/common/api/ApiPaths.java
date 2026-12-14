package com.company.inventory.common.api;

/**
 * Canonical API base path constants under {@code /api/v1}.
 */
public final class ApiPaths {

    public static final String BASE_V1 = "/api/v1";
    public static final String HEALTH = BASE_V1 + "/health";
    public static final String AUTH_BASE = BASE_V1 + "/auth";
    public static final String ME_BASE = BASE_V1 + "/me";
    public static final String MEMBERSHIPS_BASE = BASE_V1 + "/memberships";
    public static final String USERS_BASE = BASE_V1 + "/users";
    public static final String ROLES_BASE = BASE_V1 + "/roles";
    public static final String PERMISSIONS_BASE = BASE_V1 + "/permissions";
    public static final String EMPLOYEES_BASE = BASE_V1 + "/employees";
    public static final String BRANCHES_BASE = BASE_V1 + "/branches";
    public static final String WAREHOUSES_BASE = BASE_V1 + "/warehouses";
    public static final String LOCATIONS_BASE = BASE_V1 + "/locations";
    public static final String AUDIT_EVENTS_BASE = BASE_V1 + "/audit-events";
    public static final String PLATFORM_BASE = BASE_V1 + "/platform";
    public static final String CUSTOMER_PORTAL_BASE = BASE_V1 + "/customer-portal";
    public static final String COMPANIES_BASE = BASE_V1 + "/companies";
    public static final String ORGANIZATION_BASE = BASE_V1 + "/organization";
    public static final String CATEGORIES_BASE = BASE_V1 + "/categories";
    public static final String UNITS_OF_MEASURE_BASE = BASE_V1 + "/units-of-measure";
    public static final String PRODUCTS_BASE = BASE_V1 + "/products";
    public static final String VARIANTS_BASE = BASE_V1 + "/variants";
    public static final String ATTRIBUTES_BASE = BASE_V1 + "/attributes";
    public static final String CUSTOMERS_BASE = BASE_V1 + "/customers";
    public static final String SUPPLIERS_BASE = BASE_V1 + "/suppliers";
    public static final String INVENTORY_BASE = BASE_V1 + "/inventory";
    public static final String STOCK_TRANSFERS_BASE = BASE_V1 + "/stock-transfers";
    public static final String COSTING_BASE = BASE_V1 + "/costing";
    public static final String PROCUREMENT_POLICY_BASE = BASE_V1 + "/procurement/policy";
    public static final String PURCHASE_REQUESTS_BASE = BASE_V1 + "/purchase-requests";
    public static final String PURCHASE_ORDERS_BASE = BASE_V1 + "/purchase-orders";
    public static final String GOODS_RECEIPTS_BASE = BASE_V1 + "/goods-receipts";
    public static final String ORDERS_BASE = BASE_V1 + "/orders";
    public static final String PAYMENTS_BASE = BASE_V1 + "/payments";
    public static final String FULFILLMENTS_BASE = BASE_V1 + "/fulfillments";
    public static final String DELIVERIES_BASE = BASE_V1 + "/deliveries";
    public static final String RETURNS_BASE = BASE_V1 + "/returns";
    public static final String REFUNDS_BASE = BASE_V1 + "/refunds";
    public static final String NOTIFICATIONS_BASE = BASE_V1 + "/notifications";
    public static final String NOTIFICATION_PREFERENCES_BASE = BASE_V1 + "/notification-preferences";
    public static final String CUSTOMER_PORTAL_NOTIFICATIONS_BASE = CUSTOMER_PORTAL_BASE + "/notifications";
    public static final String ADMIN_NOTIFICATIONS_BASE = BASE_V1 + "/admin/notifications";
    public static final String ADMIN_BACKGROUND_JOBS_BASE = BASE_V1 + "/admin/background-jobs";
    public static final String ADMIN_OUTBOX_EVENTS_BASE = BASE_V1 + "/admin/outbox-events";
    public static final String PLATFORM_BACKGROUND_JOBS_BASE = PLATFORM_BASE + "/background-jobs";
    public static final String PLATFORM_OUTBOX_EVENTS_BASE = PLATFORM_BASE + "/outbox-events";

    private ApiPaths() {
    }
}

