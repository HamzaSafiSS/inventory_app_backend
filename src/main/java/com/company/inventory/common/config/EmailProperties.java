package com.company.inventory.common.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Typed configuration properties for outbound email delivery bound from {@code app.notifications.email.*}.
 */
@Validated
@ConfigurationProperties(prefix = "app.notifications.email")
public record EmailProperties(
        @NotNull EmailProvider provider,
        @NotBlank String fromAddress,
        @NotBlank String fromName,
        String replyTo,
        @NotBlank String frontendBaseUrl,
        @Valid @NotNull BrevoProperties brevo
) {

    public enum EmailProvider {
        LOGGING,
        BREVO
    }

    public enum BrevoTransport {
        API,
        SMTP
    }

    public record BrevoProperties(
            @NotNull BrevoTransport transport,
            @NotBlank String apiBaseUrl,
            String apiKey,
            @Min(500) @Max(60000) int connectTimeoutMs,
            @Min(500) @Max(120000) int readTimeoutMs
    ) {
    }
}

