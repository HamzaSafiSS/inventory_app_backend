package com.company.inventory.notification.application;

import com.company.inventory.notification.domain.NotificationChannel;
import com.company.inventory.notification.domain.NotificationRecipientType;
import com.company.inventory.notification.domain.NotificationStatus;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Internal notification lifecycle operations used by outbox handlers, background jobs, and system
 * alerts. User-facing reads live in {@link NotificationService}.
 */
public interface NotificationOperations {

    UUID create(CreateNotificationCommand command);

    boolean exists(UUID companyId, String deduplicationKey);

    boolean isEnabled(
            UUID companyId,
            NotificationRecipientType recipientType,
            UUID recipientId,
            String notificationType,
            NotificationChannel channel,
            boolean mandatory
    );

    void markProcessing(UUID companyId, UUID notificationId);

    void markSent(UUID companyId, UUID notificationId, String providerReference);

    void recordAttemptFailure(UUID companyId, UUID notificationId, String safeError, boolean exhausted);

    Optional<NotificationSnapshot> find(UUID companyId, UUID notificationId);

    Map<UUID, Long> countRecentDeliveryFailuresByCompany(Instant since);

    record CreateNotificationCommand(
            UUID companyId,
            NotificationRecipientType recipientType,
            UUID recipientId,
            UUID recipientMembershipId,
            String recipientAddress,
            NotificationChannel channel,
            String notificationType,
            String templateCode,
            String subject,
            String body,
            UUID sourceEventId,
            String deduplicationKey,
            String relatedEntityType,
            UUID relatedEntityId
    ) {
    }

    record NotificationSnapshot(
            UUID id,
            UUID companyId,
            NotificationChannel channel,
            NotificationRecipientType recipientType,
            UUID recipientId,
            String recipientAddress,
            String subject,
            String body,
            NotificationStatus status
    ) {
    }
}
