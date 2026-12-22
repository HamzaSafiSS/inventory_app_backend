package com.company.inventory.common.infrastructure.email;

import com.company.inventory.common.application.EmailDeliveryException;
import com.company.inventory.common.application.OutboundEmailPort;
import com.company.inventory.common.config.EmailProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Brevo Transactional Email REST API v3 adapter ({@code POST /smtp/email}).
 * Uses {@code api-key} header authentication and configurable timeouts without logging secrets or tokens.
 */
class BrevoApiOutboundEmailAdapter implements OutboundEmailPort {

    private static final Logger log = LoggerFactory.getLogger(BrevoApiOutboundEmailAdapter.class);
    private static final String BREVO_API_KEY_HEADER = "api-key";

    private final EmailProperties emailProperties;
    private final RestClient restClient;

    BrevoApiOutboundEmailAdapter(EmailProperties emailProperties, RestClient.Builder restClientBuilder) {
        EmailConfigValidator.requireBrevoApiConfigured(emailProperties);
        this.emailProperties = emailProperties;

        String baseUrl = emailProperties.brevo().apiBaseUrl().replaceAll("/+$", "");
        this.restClient = restClientBuilder
                .baseUrl(baseUrl)
                .defaultHeader(BREVO_API_KEY_HEADER, emailProperties.brevo().apiKey().trim())
                .defaultHeader(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE)
                .defaultHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                .build();
    }

    @Override
    public String sendEmail(OutboundEmailCommand command) {
        validateCommand(command);
        Map<String, Object> payload = buildPayload(command);
        try {
            BrevoSendResponse response = restClient.post()
                    .uri("/smtp/email")
                    .body(payload)
                    .retrieve()
                    .body(BrevoSendResponse.class);
            String messageId = (response != null && response.messageId() != null && !response.messageId().isBlank())
                    ? response.messageId().trim()
                    : "brevo-api-" + UUID.randomUUID();
            log.debug("Dispatched email via Brevo API messageId={} tags={}", messageId, command.tags());
            return messageId;
        } catch (RestClientResponseException ex) {
            int status = ex.getStatusCode().value();
            boolean retryable = status == 408 || status == 429 || status >= 500;
            throw new EmailDeliveryException(
                    "Brevo API rejected email delivery with HTTP status " + status,
                    ex,
                    retryable
            );
        } catch (ResourceAccessException ex) {
            throw new EmailDeliveryException("Brevo API connection/timeout error", ex, true);
        } catch (RestClientException ex) {
            throw new EmailDeliveryException("Brevo API request failed", ex, true);
        }
    }

    private Map<String, Object> buildPayload(OutboundEmailCommand command) {
        Map<String, Object> payload = new LinkedHashMap<>();

        Map<String, String> sender = new LinkedHashMap<>();
        sender.put("name", emailProperties.fromName().trim());
        sender.put("email", emailProperties.fromAddress().trim());
        payload.put("sender", sender);

        Map<String, String> recipient = new LinkedHashMap<>();
        recipient.put("email", command.toEmail().trim());
        if (command.toName() != null && !command.toName().isBlank()) {
            recipient.put("name", command.toName().trim());
        }
        payload.put("to", List.of(recipient));

        if (emailProperties.replyTo() != null && !emailProperties.replyTo().isBlank()) {
            payload.put("replyTo", Map.of("email", emailProperties.replyTo().trim()));
        }

        payload.put("subject", command.subject().trim());
        if (command.htmlBody() != null && !command.htmlBody().isBlank()) {
            payload.put("htmlContent", command.htmlBody());
        }
        if (command.textBody() != null && !command.textBody().isBlank()) {
            payload.put("textContent", command.textBody());
        }
        if (!command.tags().isEmpty()) {
            payload.put("tags", command.tags());
        }
        return payload;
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

    record BrevoSendResponse(String messageId) {
    }
}
