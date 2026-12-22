package com.company.inventory.common.infrastructure.email;

import com.company.inventory.common.application.OutboundEmailPort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.UUID;

/**
 * Safe default email adapter when {@code app.notifications.email.provider=logging}.
 * Records acceptance locally without contacting Brevo or logging recipients, bodies, or tokens.
 */
class LoggingOutboundEmailAdapter implements OutboundEmailPort {

    private static final Logger log = LoggerFactory.getLogger(LoggingOutboundEmailAdapter.class);

    @Override
    public String sendEmail(OutboundEmailCommand command) {
        String reference = "logging-" + UUID.randomUUID();
        log.info("Accepted outbound email in logging mode reference={} tags={}", reference, command.tags());
        return reference;
    }
}

