package com.company.inventory.notification.application;

import java.util.UUID;

/**
 * Outbound email adapter contract. Implementations are configurable and must never be referenced
 * directly by business modules. The default implementation logs acceptance without contacting an
 * external provider; a real provider can replace it without changing notification logic.
 */
public interface EmailNotificationSender {

    /**
     * @return a non-blank provider reference used for delivery traceability
     */
    String send(EmailMessage message);

    record EmailMessage(
            UUID companyId,
            UUID notificationId,
            String recipientAddress,
            String subject,
            String body
    ) {
    }
}
