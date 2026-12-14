package com.company.inventory.notification.application;

import com.company.inventory.common.api.PagedResponse;
import com.company.inventory.common.application.security.AuthenticatedPrincipal;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * User-facing notification inbox, preferences, and company-scoped administrative monitoring.
 */
public interface NotificationService {

    PagedResponse<NotificationView> listMine(
            AuthenticatedPrincipal principal,
            String status,
            String channel,
            Boolean unreadOnly,
            Integer page,
            Integer size,
            String sort
    );

    NotificationView getMine(AuthenticatedPrincipal principal, UUID notificationId);

    NotificationView markRead(AuthenticatedPrincipal principal, UUID notificationId);

    int markAllRead(AuthenticatedPrincipal principal);

    NotificationPreferencesView getPreferences(AuthenticatedPrincipal principal);

    NotificationPreferencesView updatePreferences(
            AuthenticatedPrincipal principal,
            List<PreferenceUpdate> updates
    );

    PagedResponse<AdminNotificationView> listCompanyNotifications(
            AuthenticatedPrincipal principal,
            String status,
            String channel,
            String recipientType,
            Integer page,
            Integer size,
            String sort
    );

    AdminNotificationSummaryView getCompanyNotificationSummary(AuthenticatedPrincipal principal);

    record NotificationView(
            UUID id,
            String notificationType,
            String channel,
            String subject,
            String body,
            String status,
            Instant readAt,
            Instant createdAt,
            String relatedEntityType,
            UUID relatedEntityId
    ) {
    }

    record PreferenceItem(
            String notificationType,
            String channel,
            boolean enabled,
            boolean mandatory
    ) {
    }

    record NotificationPreferencesView(
            List<PreferenceItem> preferences
    ) {
    }

    record PreferenceUpdate(
            String notificationType,
            String channel,
            boolean enabled
    ) {
    }

    record AdminNotificationView(
            UUID id,
            UUID companyId,
            String recipientType,
            UUID recipientId,
            UUID recipientMembershipId,
            String channel,
            String notificationType,
            String subject,
            String status,
            Instant sentAt,
            Instant deliveredAt,
            Instant readAt,
            Instant createdAt,
            long deliveryAttempts,
            String lastDeliveryError
    ) {
    }

    record AdminNotificationSummaryView(
            UUID companyId,
            long pendingCount,
            long processingCount,
            long sentCount,
            long deliveredCount,
            long readCount,
            long failedCount,
            long cancelledCount,
            long deliveryAttemptsTotal,
            long recentFailedDeliveryAttempts
    ) {
    }
}
