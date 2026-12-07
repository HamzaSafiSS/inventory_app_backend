package com.company.inventory.common.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.util.List;

/**
 * Centralized typed platform properties bound from {@code app.*}.
 */
@Validated
@ConfigurationProperties(prefix = "app")
public record AppProperties(
        @NotBlank String name,
        @NotBlank String defaultCurrency,
        @Valid CorsProperties cors,
        @Valid OpenApiProperties openApi,
        @Valid PaginationProperties pagination,
        @Valid IdempotencyProperties idempotency
) {
    public record CorsProperties(
            @NotEmpty List<String> allowedOrigins
    ) {
    }

    public record OpenApiProperties(
            boolean enabled,
            @NotBlank String title,
            @NotBlank String version,
            @NotBlank String description
    ) {
    }

    public record PaginationProperties(
            @Min(1) @Max(100) int defaultSize,
            @Min(1) @Max(500) int maxSize
    ) {
    }

    public record IdempotencyProperties(
            @Min(1) @Max(720) long ttlHours
    ) {
    }
}
