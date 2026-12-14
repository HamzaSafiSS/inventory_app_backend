package com.company.inventory.notification.domain;

import com.company.inventory.common.domain.TenantScopedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.util.UUID;

/**
 * Per-recipient opt-in/out preference for one notification type and channel. Absence of a row means
 * the non-mandatory default (enabled). Mandatory templates always override this preference.
 */
@Entity
@Table(name = "notification_preferences")
public class NotificationPreferenceEntity extends TenantScopedEntity {

    @Enumerated(EnumType.STRING)
    @Column(name = "recipient_type", nullable = false, length = 20, updatable = false)
    private NotificationRecipientType recipientType;

    @Column(name = "recipient_id", nullable = false, updatable = false)
    private UUID recipientId;

    @Column(name = "notification_type", nullable = false, length = 80, updatable = false)
    private String notificationType;

    @Enumerated(EnumType.STRING)
    @Column(name = "channel", nullable = false, length = 20, updatable = false)
    private NotificationChannel channel;

    @Column(name = "is_enabled", nullable = false)
    private boolean enabled;

    protected NotificationPreferenceEntity() {
    }

    public NotificationPreferenceEntity(
            UUID companyId,
            NotificationRecipientType recipientType,
            UUID recipientId,
            String notificationType,
            NotificationChannel channel,
            boolean enabled
    ) {
        assignCompanyId(companyId);
        this.recipientType = recipientType;
        this.recipientId = recipientId;
        this.notificationType = notificationType;
        this.channel = channel;
        this.enabled = enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public NotificationRecipientType getRecipientType() {
        return recipientType;
    }

    public UUID getRecipientId() {
        return recipientId;
    }

    public String getNotificationType() {
        return notificationType;
    }

    public NotificationChannel getChannel() {
        return channel;
    }

    public boolean isEnabled() {
        return enabled;
    }
}
