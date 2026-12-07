package com.company.inventory.common.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Typed security, JWT, cookie, password, lockout, rate-limit, and token-lifecycle
 * configuration bound from {@code app.security.*}.
 */
@Validated
@ConfigurationProperties(prefix = "app.security")
public record SecurityProperties(
        @Valid JwtProperties jwt,
        @Valid CookieProperties cookie,
        @Valid PasswordProperties password,
        @Valid LockoutProperties lockout,
        @Valid RateLimitProperties rateLimit,
        @Valid TokenTtlProperties tokenTtl,
        boolean allowInternalSelfRegistration
) {
    public record JwtProperties(
            @NotBlank String issuer,
            @NotBlank String secret,
            @Min(60) @Max(86400) long accessTokenTtlSeconds,
            @Min(300) @Max(7776000) long refreshTokenTtlSeconds,
            @Min(0) @Max(300) long clockSkewSeconds
    ) {
    }

    public record CookieProperties(
            @NotBlank String internalRefreshCookieName,
            @NotBlank String portalRefreshCookieName,
            @NotBlank String csrfCookieName,
            @NotBlank String csrfHeaderName,
            boolean secure,
            @NotBlank String sameSite
    ) {
    }

    public record PasswordProperties(
            @Min(8) @Max(64) int minLength,
            @Min(64) @Max(256) int maxLength,
            @Min(4) @Max(16) int bcryptStrength
    ) {
    }

    public record LockoutProperties(
            @Min(1) @Max(20) int maxFailedAttempts,
            @Min(1) @Max(1440) int lockoutDurationMinutes,
            @Min(1) @Max(1440) int attemptWindowMinutes
    ) {
    }

    public record RateLimitProperties(
            @Min(1) @Max(10000) int authRequestsPerMinutePerIp,
            @Min(1) @Max(1000) int recoveryRequestsPerWindow,
            @Min(1) @Max(1440) int recoveryWindowMinutes
    ) {
    }

    public record TokenTtlProperties(
            @Min(5) @Max(1440) long passwordResetMinutes,
            @Min(5) @Max(10080) long accountActivationMinutes,
            @Min(5) @Max(43200) long employeeInvitationMinutes,
            @Min(5) @Max(480) long superAdminSupportGrantMinutes
    ) {
    }
}

