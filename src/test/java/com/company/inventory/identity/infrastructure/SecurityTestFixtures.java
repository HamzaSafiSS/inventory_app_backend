package com.company.inventory.identity.infrastructure;

import com.company.inventory.common.config.SecurityProperties;

final class SecurityTestFixtures {

    private SecurityTestFixtures() {
    }

    static SecurityProperties defaultSecurityProperties() {
        return new SecurityProperties(
                new SecurityProperties.JwtProperties(
                        "enterprise-inventory",
                        "unit-test-jwt-secret-key-with-at-least-sixty-four-bytes-of-entropy!",
                        900,
                        604800,
                        30
                ),
                new SecurityProperties.CookieProperties(
                        "ei_refresh_token",
                        "ei_portal_refresh_token",
                        "XSRF-TOKEN",
                        "X-XSRF-TOKEN",
                        true,
                        "Lax"
                ),
                new SecurityProperties.PasswordProperties(10, 128, 10),
                new SecurityProperties.LockoutProperties(5, 15, 15),
                new SecurityProperties.RateLimitProperties(30, 5, 15),
                new SecurityProperties.TokenTtlProperties(30, 1440, 4320, 30),
                false
        );
    }
}

