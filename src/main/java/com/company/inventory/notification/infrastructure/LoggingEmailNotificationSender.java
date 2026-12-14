package com.company.inventory.notification.infrastructure;

import com.company.inventory.notification.application.EmailNotificationSender;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Default email adapter for environments without an approved external provider. It records provider
 * acceptance locally without transmitting messages. Logs contain identifiers only, never message
 * bodies or recipient addresses.
 */
@Component
@ConditionalOnProperty(name = "app.notifications.email.provider", havingValue = "logging", matchIfMissing = true)
class LoggingEmailNotificationSender implements EmailNotificationSender {

    private static final Logger log = LoggerFactory.getLogger(LoggingEmailNotificationSender.class);

    @Override
    public String send(EmailMessage message) {
        log.info("Accepted email notification {} for asynchronous delivery using the logging provider",
                message.notificationId());
        return "logging-" + UUID.randomUUID();
    }
}
