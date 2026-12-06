package com.company.inventory.common.api;

import com.company.inventory.common.config.AppProperties;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;

/**
 * Public platform health check endpoint verifying API responsiveness and PostgreSQL connectivity.
 */
@RestController
@RequestMapping("/api/v1/health")
@Tag(name = "System Health", description = "Foundation platform health endpoints")
public class HealthController {

    private final JdbcTemplate jdbcTemplate;
    private final AppProperties appProperties;

    public HealthController(JdbcTemplate jdbcTemplate, AppProperties appProperties) {
        this.jdbcTemplate = jdbcTemplate;
        this.appProperties = appProperties;
    }

    @GetMapping
    @Operation(summary = "Check API and database health")
    public ResponseEntity<ApiResponse<HealthStatusResponse>> checkHealth() {
        boolean dbUp = isDatabaseReachable();
        String overallStatus = dbUp ? "UP" : "DEGRADED";
        String dbStatus = dbUp ? "UP" : "DOWN";

        HealthStatusResponse payload = new HealthStatusResponse(
                appProperties.name(),
                overallStatus,
                dbStatus,
                appProperties.defaultCurrency(),
                Instant.now()
        );

        if (dbUp) {
            return ResponseEntity.ok(ApiResponse.ok("Health check completed", payload));
        }

        ApiError error = ApiError.of(
                "DATABASE_UNAVAILABLE",
                "Database connectivity check failed",
                HttpStatus.SERVICE_UNAVAILABLE.value(),
                "/api/v1/health"
        );
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(new ApiResponse<>(
                        false,
                        error.message(),
                        payload,
                        error,
                        Instant.now(),
                        MDC.get(ApiResponse.CORRELATION_ID_MDC_KEY)
                ));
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
