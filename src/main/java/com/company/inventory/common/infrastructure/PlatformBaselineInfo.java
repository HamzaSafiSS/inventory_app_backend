package com.company.inventory.common.infrastructure;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

/**
 * Minimal baseline entity verifying Flyway migration execution and Hibernate schema validation
 * against PostgreSQL during Phase 4 setup.
 */
@Entity
@Table(name = "platform_baseline_info")
public class PlatformBaselineInfo {

    @Id
    private Short id;

    @Column(name = "baseline_version", nullable = false, length = 32)
    private String baselineVersion;

    @Column(name = "default_currency", nullable = false, length = 3)
    private String defaultCurrency;

    @Column(name = "initialized_at", nullable = false)
    private Instant initializedAt;

    protected PlatformBaselineInfo() {
    }

    public Short getId() {
        return id;
    }

    public String getBaselineVersion() {
        return baselineVersion;
    }

    public String getDefaultCurrency() {
        return defaultCurrency;
    }

    public Instant getInitializedAt() {
        return initializedAt;
    }
}

