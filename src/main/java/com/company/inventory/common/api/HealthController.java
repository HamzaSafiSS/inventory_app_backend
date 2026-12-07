package com.company.inventory.common.api;

import com.company.inventory.common.application.SystemHealthService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Public platform health check endpoint verifying API responsiveness and PostgreSQL connectivity.
 */
@RestController
@RequestMapping(ApiPaths.HEALTH)
@Tag(name = "System Health", description = "Foundation platform health endpoints")
public class HealthController {

    private final SystemHealthService systemHealthService;

    public HealthController(SystemHealthService systemHealthService) {
        this.systemHealthService = systemHealthService;
    }

    @GetMapping
    @Operation(summary = "Check API and database health")
    public ResponseEntity<ApiResponse<HealthStatusResponse>> checkHealth() {
        HealthStatusResponse payload = systemHealthService.checkHealth();
        if ("UP".equals(payload.databaseStatus())) {
            return ResponseEntity.ok(ApiResponse.ok("Health check completed", payload));
        }

        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(ApiResponse.degraded(
                        "Database connectivity check failed",
                        payload,
                        List.of(ApiErrorDetail.of("DATABASE_UNAVAILABLE", "Database connectivity check failed"))
                ));
    }
}
