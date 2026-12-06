package com.company.inventory.common.api;

import java.time.Instant;

/**
 * System health payload returned by the versioned health endpoint.
 */
public record HealthStatusResponse(
        String application,
        String status,
        String databaseStatus,
        String defaultCurrency,
        Instant checkedAt
) {
}

