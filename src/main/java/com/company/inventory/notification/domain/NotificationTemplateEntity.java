package com.company.inventory.notification.domain;

import com.company.inventory.common.domain.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.util.UUID;

/**
 * Versioned, channel-specific message template. {@code companyId == null} denotes a platform
 * baseline template; a company row overrides the platform template for the same code and channel.
 */
@Entity
@Table(name = "notification_templates")
public class NotificationTemplateEntity extends BaseEntity {

    @Column(name = "company_id", updatable = false)
    private UUID companyId;

    @Column(name = "template_code", nullable = false, length = 80, updatable = false)
    private String templateCode;

    @Column(name = "notification_type", nullable = false, length = 80, updatable = false)
    private String notificationType;

    @Enumerated(EnumType.STRING)
    @Column(name = "channel", nullable = false, length = 20, updatable = false)
    private NotificationChannel channel;

    @Column(name = "subject", length = 255)
    private String subject;

    @Column(name = "body", nullable = false, columnDefinition = "TEXT")
    private String body;

    @Column(name = "variables", columnDefinition = "TEXT")
    private String variables;

    @Column(name = "language", nullable = false, length = 10)
    private String language;

    @Column(name = "is_active", nullable = false)
    private boolean active;

    @Column(name = "is_mandatory", nullable = false)
    private boolean mandatory;

    @Column(name = "template_version", nullable = false)
    private int templateVersion;

    protected NotificationTemplateEntity() {
    }

    public NotificationTemplateEntity(
            UUID companyId,
            String templateCode,
            String notificationType,
            NotificationChannel channel,
            String subject,
            String body,
            String variables,
            String language,
            boolean active,
            boolean mandatory,
            int templateVersion
    ) {
        this.companyId = companyId;
        this.templateCode = templateCode;
        this.notificationType = notificationType;
        this.channel = channel;
        this.subject = subject;
        this.body = body;
        this.variables = variables;
        this.language = language;
        this.active = active;
        this.mandatory = mandatory;
        this.templateVersion = templateVersion;
    }

    public UUID getCompanyId() {
        return companyId;
    }

    public String getTemplateCode() {
        return templateCode;
    }

    public String getNotificationType() {
        return notificationType;
    }

    public NotificationChannel getChannel() {
        return channel;
    }

    public String getSubject() {
        return subject;
    }

    public String getBody() {
        return body;
    }

    public String getVariables() {
        return variables;
    }

    public String getLanguage() {
        return language;
    }

    public boolean isActive() {
        return active;
    }

    public boolean isMandatory() {
        return mandatory;
    }

    public int getTemplateVersion() {
        return templateVersion;
    }
}
