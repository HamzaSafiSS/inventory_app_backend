package com.company.inventory.common.infrastructure.email;

import com.company.inventory.common.application.EmailDeliveryException;
import com.company.inventory.common.application.OutboundEmailPort;
import com.company.inventory.common.config.EmailProperties;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.mail.MailAuthenticationException;
import org.springframework.mail.MailException;
import org.springframework.mail.MailParseException;
import org.springframework.mail.MailPreparationException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;

import java.io.UnsupportedEncodingException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * Brevo SMTP relay adapter backed by Spring's {@link JavaMailSender}.
 * Credentials, host, and port are bound externally via {@code spring.mail.*}.
 */
class BrevoSmtpOutboundEmailAdapter implements OutboundEmailPort {

    private static final Logger log = LoggerFactory.getLogger(BrevoSmtpOutboundEmailAdapter.class);
    private static final String BREVO_TAG_HEADER = "X-Mailin-Tag";

    private final JavaMailSender mailSender;
    private final EmailProperties emailProperties;

    BrevoSmtpOutboundEmailAdapter(
            JavaMailSender mailSender,
            EmailProperties emailProperties,
            String smtpHost,
            Integer smtpPort,
            String smtpUsername,
            String smtpPassword
    ) {
        EmailConfigValidator.requireBrevoSmtpConfigured(
                emailProperties, smtpHost, smtpPort, smtpUsername, smtpPassword
        );
        this.mailSender = mailSender;
        this.emailProperties = emailProperties;
    }

    @Override
    public String sendEmail(OutboundEmailCommand command) {
        validateCommand(command);
        try {
            MimeMessage mimeMessage = mailSender.createMimeMessage();
            boolean hasHtml = command.htmlBody() != null && !command.htmlBody().isBlank();
            boolean hasText = command.textBody() != null && !command.textBody().isBlank();

            MimeMessageHelper helper = new MimeMessageHelper(
                    mimeMessage,
                    hasHtml && hasText,
                    StandardCharsets.UTF_8.name()
            );

            helper.setFrom(new InternetAddress(
                    emailProperties.fromAddress().trim(),
                    emailProperties.fromName().trim(),
                    StandardCharsets.UTF_8.name()
            ));

            if (command.toName() != null && !command.toName().isBlank()) {
                helper.setTo(new InternetAddress(
                        command.toEmail().trim(),
                        command.toName().trim(),
                        StandardCharsets.UTF_8.name()
                ));
            } else {
                helper.setTo(command.toEmail().trim());
            }

            if (emailProperties.replyTo() != null && !emailProperties.replyTo().isBlank()) {
                helper.setReplyTo(emailProperties.replyTo().trim());
            }

            helper.setSubject(command.subject().trim());
            if (hasHtml && hasText) {
                helper.setText(command.textBody(), command.htmlBody());
            } else if (hasHtml) {
                helper.setText(command.htmlBody(), true);
            } else {
                helper.setText(command.textBody(), false);
            }

            if (!command.tags().isEmpty()) {
                mimeMessage.setHeader(BREVO_TAG_HEADER, String.join(",", command.tags()));
            }

            mailSender.send(mimeMessage);
            String messageId = mimeMessage.getMessageID();
            String reference = (messageId != null && !messageId.isBlank())
                    ? messageId.trim()
                    : "brevo-smtp-" + UUID.randomUUID();
            log.debug("Dispatched email via Brevo SMTP messageId={} tags={}", reference, command.tags());
            return reference;
        } catch (MailAuthenticationException | MailParseException | MailPreparationException ex) {
            throw new EmailDeliveryException("Brevo SMTP configuration or message error", ex, false);
        } catch (MailException ex) {
            throw new EmailDeliveryException("Brevo SMTP delivery failed", ex, true);
        } catch (MessagingException | UnsupportedEncodingException ex) {
            throw new EmailDeliveryException("Failed to construct MIME email message", ex, false);
        }
    }

    private static void validateCommand(OutboundEmailCommand command) {
        if (command == null || command.toEmail() == null || command.toEmail().isBlank()) {
            throw new EmailDeliveryException("Recipient email address is required", false);
        }
        if (command.subject() == null || command.subject().isBlank()) {
            throw new EmailDeliveryException("Email subject is required", false);
        }
        boolean hasHtml = command.htmlBody() != null && !command.htmlBody().isBlank();
        boolean hasText = command.textBody() != null && !command.textBody().isBlank();
        if (!hasHtml && !hasText) {
            throw new EmailDeliveryException("Email body content is required", false);
        }
    }
}
