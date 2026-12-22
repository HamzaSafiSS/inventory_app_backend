package com.company.inventory.notification.infrastructure;

import com.company.inventory.common.application.OutboundEmailPort;
import com.company.inventory.notification.application.EmailNotificationSender;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Delegates asynchronous notification emails to the configured {@link OutboundEmailPort}
 * provider (logging in local/test or Brevo API/SMTP when configured).
 */
@Component
class OutboundEmailNotificationSender implements EmailNotificationSender {

    private final OutboundEmailPort outboundEmailPort;

    OutboundEmailNotificationSender(OutboundEmailPort outboundEmailPort) {
        this.outboundEmailPort = outboundEmailPort;
    }

    @Override
    public String send(EmailMessage message) {
        String htmlBody = toHtmlParagraph(message.body());
        return outboundEmailPort.sendEmail(new OutboundEmailPort.OutboundEmailCommand(
                message.recipientAddress(),
                null,
                message.subject(),
                htmlBody,
                message.body(),
                List.of("notification")
        ));
    }

    private static String toHtmlParagraph(String body) {
        if (body == null || body.isBlank()) {
            return "";
        }
        String withLineBreaks = body
                .replace("\r\n", "\n")
                .replace("\n", "<br/>");
        return "<div style=\"font-family:Arial,sans-serif;line-height:1.5;color:#111827;\">"
                + withLineBreaks
                + "</div>";
    }
}

