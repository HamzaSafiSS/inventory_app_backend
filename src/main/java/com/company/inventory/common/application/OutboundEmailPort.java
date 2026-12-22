package com.company.inventory.common.application;

import java.util.List;

/**
 * Shared outbound transactional email delivery contract used across modules.
 * Concrete implementations are selected via configuration without modifying business logic.
 */
public interface OutboundEmailPort {

    /**
     * Dispatches an email through the configured provider.
     *
     * @param command email payload and recipient details
     * @return non-blank provider reference or message identifier for delivery traceability
     */
    String sendEmail(OutboundEmailCommand command);

    record OutboundEmailCommand(
            String toEmail,
            String toName,
            String subject,
            String htmlBody,
            String textBody,
            List<String> tags
    ) {
        public OutboundEmailCommand {
            tags = tags == null ? List.of() : List.copyOf(tags);
        }
    }
}

