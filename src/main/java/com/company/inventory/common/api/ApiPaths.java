package com.company.inventory.common.api;

/**
 * Canonical API base path constants under {@code /api/v1}.
 */
public final class ApiPaths {

    public static final String BASE_V1 = "/api/v1";
    public static final String HEALTH = BASE_V1 + "/health";
    public static final String AUTH_BASE = BASE_V1 + "/auth";
    public static final String ME_BASE = BASE_V1 + "/me";
    public static final String PLATFORM_BASE = BASE_V1 + "/platform";
    public static final String CUSTOMER_PORTAL_BASE = BASE_V1 + "/customer-portal";

    private ApiPaths() {
    }
}

