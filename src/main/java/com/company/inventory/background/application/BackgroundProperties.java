package com.company.inventory.background.application;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

/**
 * Configurable worker, retry, scheduling, monitoring, and recurring maintenance policies for outbox
 * processing and background jobs. Values are operational defaults (not fixed business rules) and
 * are bound from {@code app.background}.
 */
@Validated
@ConfigurationProperties(prefix = "app.background")
public record BackgroundProperties(
        boolean schedulingEnabled,
        @Valid @NotNull WorkerProperties outbox,
        @Valid @NotNull WorkerProperties jobs,
        @Valid MonitoringProperties monitoring,
        @Valid MaintenanceProperties maintenance
) {
    public BackgroundProperties {
        if (monitoring == null) {
            monitoring = MonitoringProperties.defaults();
        }
        if (maintenance == null) {
            maintenance = MaintenanceProperties.defaults();
        }
    }

    public record WorkerProperties(
            boolean enabled,
            @Min(1) @Max(500) int batchSize,
            @NotNull Duration fixedDelay,
            @Min(1) @Max(50) int maxAttempts,
            @NotNull Duration initialDelay,
            @DecimalMin("1.0") double multiplier,
            @NotNull Duration maxDelay,
            @NotNull Duration staleTimeout
    ) {
    }

    public record MonitoringProperties(
            boolean enabled,
            @NotNull Duration fixedDelay,
            @NotNull Duration alertCooldown,
            @Min(1) long jobBacklogThreshold,
            @NotNull Duration outboxDelayThreshold,
            @NotNull Duration longRunningJobThreshold,
            @Min(1) long repeatedNotificationFailureThreshold,
            @NotNull Duration notificationFailureLookback
    ) {
        public static MonitoringProperties defaults() {
            return new MonitoringProperties(
                    true,
                    Duration.ofMinutes(1),
                    Duration.ofMinutes(15),
                    100L,
                    Duration.ofMinutes(5),
                    Duration.ofMinutes(2),
                    10L,
                    Duration.ofMinutes(15)
            );
        }
    }

    public record MaintenanceProperties(
            boolean enabled,
            @NotNull Duration fixedDelay,
            @NotNull Duration lockLease,
            @NotNull Duration idempotencyCleanupInterval,
            @NotNull Duration idempotencyRetentionGrace,
            @NotNull Duration reservationExpiryInterval
    ) {
        public static MaintenanceProperties defaults() {
            return new MaintenanceProperties(
                    true,
                    Duration.ofMinutes(5),
                    Duration.ofMinutes(2),
                    Duration.ofHours(1),
                    Duration.ofHours(1),
                    Duration.ofMinutes(5)
            );
        }
    }
}
