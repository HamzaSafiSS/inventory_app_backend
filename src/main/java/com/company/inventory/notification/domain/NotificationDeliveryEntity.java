package com.company.inventory.notification.domain;

import com.company.inventory.common.domain.AppendOnlyEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * Immutable record of one notification delivery attempt, preserving provider references and safe
 * error text for monitoring.
 */
@Entity
@Table(name = "notification_deliveries")
public class NotificationDeliveryEntity extends AppendOnlyEntity {

    @Column(name = "company_id", nullable = false, updatable = false)
    private UUID companyId;

    @Column(name = "notification_id", nullable = false, updatable = false)
    private UUID notificationId;

    @Enumerated(EnumType.STRING)
    @Column(name = "channel", nullable = false, length = 20, updatable = false)
    private NotificationChannel channel;

    @Column(name = "attempt_number", nullable = false, updatable = false)
    private int attemptNumber;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20, updatable = false)
    private NotificationDeliveryStatus status;

    @Column(name = "provider_reference", length = 150, updatable = false)
    private String providerReference;

    @Column(name = "error_message", columnDefinition = "TEXT", updatable = false)
    private String errorMessage;

    @Column(name = "attempted_at", nullable = false, updatable = false)
    private Instant attemptedAt;

    protected NotificationDeliveryEntity() {
    }

    public NotificationDeliveryEntity(
            UUID companyId,
            UUID notificationId,
            NotificationChannel channel,
            int attemptNumber,
            NotificationDeliveryStatus status,
            String providerReference,
            String errorMessage,
            Instant attemptedAt
    ) {
        this.companyId = companyId;
        this.notificationId = notificationId;
        this.channel = channel;
        this.attemptNumber = attemptNumber;
        this.status = status;
        this.providerReference = providerReference;
        this.errorMessage = errorMessage;
        this.attemptedAt = attemptedAt;
    }

    public UUID getCompanyId() {
        return companyId;
    }

    public UUID getNotificationId() {
        return notificationId;
    }

    public NotificationChannel getChannel() {
        return channel;
    }

    public int getAttemptNumber() {
        return attemptNumber;
    }

    public NotificationDeliveryStatus getStatus() {
        return status;
    }

    public String getProviderReference() {
        return providerReference;
    }

    public String getErrorMessage() {
        return errorMessage;
    }

    public Instant getAttemptedAt() {
        return attemptedAt;
    }
}
