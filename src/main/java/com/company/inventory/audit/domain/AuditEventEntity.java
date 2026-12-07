package com.company.inventory.audit.domain;

import com.company.inventory.common.domain.AppendOnlyEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * Append-only audit log record stored in {@code audit_events}.
 * Protected against update/delete by {@link AppendOnlyEntity} JPA lifecycle hooks
 * and the PostgreSQL {@code trg_audit_events_immutable} trigger.
 */
@Entity
@Table(name = "audit_events")
public class AuditEventEntity extends AppendOnlyEntity {

    @Column(name = "company_id", updatable = false)
    private UUID companyId;

    @Column(name = "actor_user_id", updatable = false)
    private UUID actorUserId;

    @Enumerated(EnumType.STRING)
    @Column(name = "actor_type", nullable = false, length = 30, updatable = false)
    private AuditActorType actorType;

    @Column(name = "action", nullable = false, length = 100, updatable = false)
    private String action;

    @Column(name = "entity_type", nullable = false, length = 100, updatable = false)
    private String entityType;

    @Column(name = "entity_id", updatable = false)
    private UUID entityId;

    @Column(name = "old_values", columnDefinition = "TEXT", updatable = false)
    private String oldValues;

    @Column(name = "new_values", columnDefinition = "TEXT", updatable = false)
    private String newValues;

    @Column(name = "ip_address", length = 64, updatable = false)
    private String ipAddress;

    @Column(name = "correlation_id", length = 64, updatable = false)
    private String correlationId;

    @Enumerated(EnumType.STRING)
    @Column(name = "outcome", nullable = false, length = 30, updatable = false)
    private AuditOutcome outcome;

    @Column(name = "reason", columnDefinition = "TEXT", updatable = false)
    private String reason;

    @Column(name = "occurred_at", nullable = false, updatable = false)
    private Instant occurredAt;

    protected AuditEventEntity() {
    }

    public AuditEventEntity(
            UUID companyId,
            UUID actorUserId,
            AuditActorType actorType,
            String action,
            String entityType,
            UUID entityId,
            String oldValues,
            String newValues,
            String ipAddress,
            String correlationId,
            AuditOutcome outcome,
            String reason,
            Instant occurredAt
    ) {
        this.companyId = companyId;
        this.actorUserId = actorUserId;
        this.actorType = actorType;
        this.action = action;
        this.entityType = entityType;
        this.entityId = entityId;
        this.oldValues = oldValues;
        this.newValues = newValues;
        this.ipAddress = ipAddress;
        this.correlationId = correlationId;
        this.outcome = outcome;
        this.reason = reason;
        this.occurredAt = occurredAt != null ? occurredAt : Instant.now();
    }

    public UUID getCompanyId() {
        return companyId;
    }

    public UUID getActorUserId() {
        return actorUserId;
    }

    public AuditActorType getActorType() {
        return actorType;
    }

    public String getAction() {
        return action;
    }

    public String getEntityType() {
        return entityType;
    }

    public UUID getEntityId() {
        return entityId;
    }

    public String getOldValues() {
        return oldValues;
    }

    public String getNewValues() {
        return newValues;
    }

    public String getIpAddress() {
        return ipAddress;
    }

    public String getCorrelationId() {
        return correlationId;
    }

    public AuditOutcome getOutcome() {
        return outcome;
    }

    public String getReason() {
        return reason;
    }

    public Instant getOccurredAt() {
        return occurredAt;
    }
}

