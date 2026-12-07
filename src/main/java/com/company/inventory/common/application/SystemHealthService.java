package com.company.inventory.common.application;

import com.company.inventory.common.api.HealthStatusResponse;
import com.company.inventory.common.config.AppProperties;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

/**
 * Application service evaluating platform and PostgreSQL readiness.
 */
@Service
public class SystemHealthService {

    private final JdbcTemplate jdbcTemplate;
    private final AppProperties appProperties;

    public SystemHealthService(JdbcTemplate jdbcTemplate, AppProperties appProperties) {
        this.jdbcTemplate = jdbcTemplate;
        this.appProperties = appProperties;
    }

    @Transactional(readOnly = true)
    public HealthStatusResponse checkHealth() {
        boolean dbUp = isDatabaseReachable();
        return new HealthStatusResponse(
                appProperties.name(),
                dbUp ? "UP" : "DEGRADED",
                dbUp ? "UP" : "DOWN",
                appProperties.defaultCurrency(),
                Instant.now()
        );
    }

    private boolean isDatabaseReachable() {
        try {
            Integer result = jdbcTemplate.queryForObject("SELECT 1", Integer.class);
            return result != null && result == 1;
        } catch (Exception _) {
            return false;
        }
    }
}

