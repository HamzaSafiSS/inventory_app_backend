package com.company.inventory.common.infrastructure.email;

import com.company.inventory.common.config.EmailProperties;

import java.util.Locale;

/**
 * Validates that required email configuration values are populated with real credentials
 * (not blank or unreplaced placeholders) when live Brevo delivery is enabled.
 */
final class EmailConfigValidator {

    private EmailConfigValidator() {
    }

    static boolean isMissingOrPlaceholder(String value) {
        if (value == null) {
            return true;
        }
        String trimmed = value.trim();
        if (trimmed.isEmpty()) {
            return true;
        }
        String upper = trimmed.toUpperCase(Locale.ROOT);
        return upper.startsWith("REPLACE_WITH_")
                || upper.startsWith("YOUR_")
                || upper.contains("PLACEHOLDER")
                || "CHANGE_ME".equals(upper);
    }

    static void requireSenderConfigured(EmailProperties properties) {
        if (isMissingOrPlaceholder(properties.fromAddress())) {
            throw new IllegalStateException(
                    "app.notifications.email.from-address (EMAIL_FROM_ADDRESS) must be configured when Brevo email provider is enabled"
            );
        }
    }

    static void requireBrevoApiConfigured(EmailProperties properties) {
        requireSenderConfigured(properties);
        if (isMissingOrPlaceholder(properties.brevo().apiKey())) {
            throw new IllegalStateException(
                    "app.notifications.email.brevo.api-key (BREVO_API_KEY) must be configured when Brevo API transport is enabled"
            );
        }
    }

    static void requireBrevoSmtpConfigured(
            EmailProperties properties,
            String smtpHost,
            Integer smtpPort,
            String smtpUsername,
            String smtpPassword
    ) {
        requireSenderConfigured(properties);
        if (isMissingOrPlaceholder(smtpHost)) {
            throw new IllegalStateException(
                    "spring.mail.host (BREVO_SMTP_HOST) must be configured when Brevo SMTP transport is enabled"
            );
        }
        if (smtpPort == null || smtpPort <= 0) {
            throw new IllegalStateException(
                    "spring.mail.port (BREVO_SMTP_PORT) must be a valid port when Brevo SMTP transport is enabled"
            );
        }
        if (isMissingOrPlaceholder(smtpUsername) || isMissingOrPlaceholder(smtpPassword)) {
            throw new IllegalStateException(
                    "spring.mail.username (BREVO_SMTP_USERNAME) and spring.mail.password (BREVO_SMTP_PASSWORD) "
                            + "must be configured when Brevo SMTP transport is enabled"
            );
        }
    }
}

