package com.company.inventory.notification.infrastructure;

import com.company.inventory.background.application.BackgroundJobContext;
import com.company.inventory.background.application.BackgroundJobHandler;
import com.company.inventory.background.application.PermanentBackgroundJobException;
import com.company.inventory.common.application.EmailDeliveryException;
import com.company.inventory.notification.application.EmailNotificationSender;
import com.company.inventory.notification.application.NotificationOperations;
import com.company.inventory.notification.domain.NotificationChannel;
import com.company.inventory.notification.domain.NotificationStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.util.Map;
import java.util.UUID;

/**
 * Asynchronous email delivery job. The external send happens behind the
 * {@link EmailNotificationSender} port; delivery status and attempts are persisted by
 * {@link NotificationOperations}.
 */
@Component
class NotificationEmailJobHandler implements BackgroundJobHandler {

    static final String JOB_TYPE = "NOTIFICATION_EMAIL_DELIVERY";
    private static final Logger log = LoggerFactory.getLogger(NotificationEmailJobHandler.class);
    private static final TypeReference<Map<String, Object>> PAYLOAD_TYPE = new TypeReference<>() {
    };

    private final NotificationOperations notificationOperations;
    private final EmailNotificationSender emailNotificationSender;
    private final ObjectMapper objectMapper;

    NotificationEmailJobHandler(
            NotificationOperations notificationOperations,
            EmailNotificationSender emailNotificationSender,
            ObjectMapper objectMapper
    ) {
        this.notificationOperations = notificationOperations;
        this.emailNotificationSender = emailNotificationSender;
        this.objectMapper = objectMapper;
    }

    @Override
    public String jobType() {
        return JOB_TYPE;
    }

    @Override
    public void execute(BackgroundJobContext context) {
        UUID notificationId = notificationId(context.payload());
        NotificationOperations.NotificationSnapshot notification = notificationOperations
                .find(context.companyId(), notificationId)
                .orElseThrow(() -> new PermanentBackgroundJobException(
                        "Notification " + notificationId + " no longer exists"));
        if (notification.status() == NotificationStatus.SENT
                || notification.status() == NotificationStatus.DELIVERED
                || notification.status() == NotificationStatus.READ) {
            return;
        }
        if (notification.channel() != NotificationChannel.EMAIL) {
            throw new PermanentBackgroundJobException(
                    "Notification " + notificationId + " is not an email notification");
        }
        if (notification.recipientAddress() == null || notification.recipientAddress().isBlank()) {
            throw new PermanentBackgroundJobException(
                    "Notification " + notificationId + " has no recipient email address");
        }
        notificationOperations.markProcessing(context.companyId(), notificationId);
        String providerReference;
        try {
            providerReference = emailNotificationSender.send(new EmailNotificationSender.EmailMessage(
                    context.companyId(),
                    notificationId,
                    notification.recipientAddress(),
                    notification.subject(),
                    notification.body()
            ));
        } catch (EmailDeliveryException ex) {
            if (!ex.isRetryable()) {
                throw new PermanentBackgroundJobException(ex.getMessage(), ex);
            }
            throw ex;
        }
        notificationOperations.markSent(context.companyId(), notificationId, providerReference);
        log.debug("Delivered email notification {} for attempt {}", notificationId, context.attemptNumber());
    }

    @Override
    public void onAttemptFailure(BackgroundJobContext context, Throwable error, boolean exhausted) {
        try {
            UUID notificationId = notificationId(context.payload());
            notificationOperations.recordAttemptFailure(
                    context.companyId(),
                    notificationId,
                    safeError(error),
                    exhausted
            );
        } catch (RuntimeException recordingError) {
            log.warn("Unable to record email delivery failure for notification job {}: {}",
                    context.jobId(), safeError(recordingError));
        }
    }

    private UUID notificationId(String payload) {
        try {
            Map<String, Object> parsed = objectMapper.readValue(payload, PAYLOAD_TYPE);
            Object value = parsed.get("notificationId");
            if (value == null) {
                throw new PermanentBackgroundJobException("Email job payload is missing notificationId");
            }
            return UUID.fromString(String.valueOf(value));
        } catch (PermanentBackgroundJobException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            throw new PermanentBackgroundJobException("Email job payload is invalid", ex);
        }
    }

    private static String safeError(Throwable error) {
        if (error == null) {
            return "Unknown email delivery failure";
        }
        String message = error.getMessage();
        String type = error.getClass().getSimpleName();
        String combined = message == null || message.isBlank() ? type : type + ": " + message;
        return combined.length() <= 500 ? combined : combined.substring(0, 500);
    }
}
