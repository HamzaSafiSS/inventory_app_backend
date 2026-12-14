package com.company.inventory.notification.domain;

import com.company.inventory.common.domain.TenantScopedEntity;
import com.company.inventory.common.exception.BusinessRuleException;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * Durable notification addressed to exactly one internal user or one portal customer. The
 * deduplication key prevents duplicate business effects when an event is processed more than once.
 */
@Entity
@Table(name = "notifications")
public class NotificationEntity extends TenantScopedEntity {

    @Enumerated(EnumType.STRING)
    @Column(name = "recipient_type", nullable = false, length = 20, updatable = false)
    private NotificationRecipientType recipientType;

    @Column(name = "recipient_id", nullable = false, updatable = false)
    private UUID recipientId;

    @Column(name = "recipient_membership_id", updatable = false)
    private UUID recipientMembershipId;

    @Column(name = "recipient_address", length = 255, updatable = false)
    private String recipientAddress;

    @Enumerated(EnumType.STRING)
    @Column(name = "channel", nullable = false, length = 20, updatable = false)
    private NotificationChannel channel;

    @Column(name = "notification_type", nullable = false, length = 80, updatable = false)
    private String notificationType;

    @Column(name = "template_code", length = 80, updatable = false)
    private String templateCode;

    @Column(name = "subject", length = 255, updatable = false)
    private String subject;

    @Column(name = "body", nullable = false, columnDefinition = "TEXT", updatable = false)
    private String body;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private NotificationStatus status;

    @Column(name = "read_at")
    private Instant readAt;

    @Column(name = "sent_at")
    private Instant sentAt;

    @Column(name = "delivered_at")
    private Instant deliveredAt;

    @Column(name = "source_event_id", updatable = false)
    private UUID sourceEventId;

    @Column(name = "deduplication_key", nullable = false, length = 300, updatable = false)
    private String deduplicationKey;

    @Column(name = "related_entity_type", length = 80, updatable = false)
    private String relatedEntityType;

    @Column(name = "related_entity_id", updatable = false)
    private UUID relatedEntityId;

    protected NotificationEntity() {
    }

    public NotificationEntity(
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
        assignCompanyId(companyId);
        this.recipientType = recipientType;
        this.recipientId = recipientId;
        this.recipientMembershipId = recipientMembershipId;
        this.recipientAddress = recipientAddress;
        this.channel = channel;
        this.notificationType = notificationType;
        this.templateCode = templateCode;
        this.subject = subject;
        this.body = body;
        this.sourceEventId = sourceEventId;
        this.deduplicationKey = deduplicationKey;
        this.relatedEntityType = relatedEntityType;
        this.relatedEntityId = relatedEntityId;
        this.status = NotificationStatus.PENDING;
    }

    public void markProcessing() {
        if (status == NotificationStatus.READ
                || status == NotificationStatus.DELIVERED
                || status == NotificationStatus.SENT
                || status == NotificationStatus.CANCELLED) {
            return;
        }
        this.status = NotificationStatus.PROCESSING;
    }

    public void markSent(Instant now) {
        if (status == NotificationStatus.READ
                || status == NotificationStatus.CANCELLED
                || status == NotificationStatus.DELIVERED) {
            return;
        }
        this.status = NotificationStatus.SENT;
        this.sentAt = now;
    }

    public void markDelivered(Instant now) {
        this.status = NotificationStatus.DELIVERED;
        this.sentAt = now;
        this.deliveredAt = now;
    }

    public void markFailed(Instant now) {
        if (status == NotificationStatus.READ
                || status == NotificationStatus.CANCELLED
                || status == NotificationStatus.SENT
                || status == NotificationStatus.DELIVERED) {
            return;
        }
        this.status = NotificationStatus.FAILED;
        this.deliveredAt = null;
    }

    public NotificationStatus read(Instant now) {
        if (status == NotificationStatus.CANCELLED) {
            throw new BusinessRuleException(
                    "NOTIFICATION_CANCELLED",
                    "A cancelled notification cannot be marked as read"
            );
        }
        if (status != NotificationStatus.READ) {
            this.status = NotificationStatus.READ;
            this.readAt = now;
        }
        return status;
    }

    public NotificationRecipientType getRecipientType() {
        return recipientType;
    }

    public UUID getRecipientId() {
        return recipientId;
    }

    public UUID getRecipientMembershipId() {
        return recipientMembershipId;
    }

    public String getRecipientAddress() {
        return recipientAddress;
    }

    public NotificationChannel getChannel() {
        return channel;
    }

    public String getNotificationType() {
        return notificationType;
    }

    public String getTemplateCode() {
        return templateCode;
    }

    public String getSubject() {
        return subject;
    }

    public String getBody() {
        return body;
    }

    public NotificationStatus getStatus() {
        return status;
    }

    public Instant getReadAt() {
        return readAt;
    }

    public Instant getSentAt() {
        return sentAt;
    }

    public Instant getDeliveredAt() {
        return deliveredAt;
    }

    public UUID getSourceEventId() {
        return sourceEventId;
    }

    public String getDeduplicationKey() {
        return deduplicationKey;
    }

    public String getRelatedEntityType() {
        return relatedEntityType;
    }

    public UUID getRelatedEntityId() {
        return relatedEntityId;
    }
}
