package com.company.inventory.delivery.domain;

import com.company.inventory.common.domain.AppendOnlyEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "delivery_status_history")
public class DeliveryStatusHistoryEntity extends AppendOnlyEntity {

    @Column(name = "company_id", nullable = false, updatable = false)
    private UUID companyId;

    @Column(name = "delivery_id", nullable = false, updatable = false)
    private UUID deliveryId;

    @Enumerated(EnumType.STRING)
    @Column(name = "from_status", updatable = false, length = 30)
    private DeliveryStatus fromStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "to_status", nullable = false, updatable = false, length = 30)
    private DeliveryStatus toStatus;

    @Column(name = "reason", updatable = false, columnDefinition = "TEXT")
    private String reason;

    @Column(name = "notes", updatable = false, columnDefinition = "TEXT")
    private String notes;

    @Column(name = "actor_user_id", updatable = false)
    private UUID actorUserId;

    @Column(name = "actor_type", nullable = false, updatable = false, length = 30)
    private String actorType;

    @Column(name = "personnel_membership_id", updatable = false)
    private UUID personnelMembershipId;

    @Column(name = "occurred_at", nullable = false, updatable = false)
    private Instant occurredAt;

    protected DeliveryStatusHistoryEntity() {
    }

    public DeliveryStatusHistoryEntity(
            UUID companyId,
            UUID deliveryId,
            DeliveryStatus fromStatus,
            DeliveryStatus toStatus,
            String reason,
            String notes,
            UUID actorUserId,
            String actorType,
            UUID personnelMembershipId,
            Instant occurredAt
    ) {
        this.companyId = Objects.requireNonNull(companyId, "companyId is required");
        this.deliveryId = Objects.requireNonNull(deliveryId, "deliveryId is required");
        this.fromStatus = fromStatus;
        this.toStatus = Objects.requireNonNull(toStatus, "toStatus is required");
        this.reason = reason;
        this.notes = notes;
        this.actorUserId = actorUserId;
        this.actorType = actorType != null ? actorType : "INTERNAL_USER";
        this.personnelMembershipId = personnelMembershipId;
        this.occurredAt = occurredAt != null ? occurredAt : Instant.now();
    }

    public UUID getCompanyId() {
        return companyId;
    }

    public UUID getDeliveryId() {
        return deliveryId;
    }

    public DeliveryStatus getFromStatus() {
        return fromStatus;
    }

    public DeliveryStatus getToStatus() {
        return toStatus;
    }

    public String getReason() {
        return reason;
    }

    public String getNotes() {
        return notes;
    }

    public UUID getActorUserId() {
        return actorUserId;
    }

    public String getActorType() {
        return actorType;
    }

    public UUID getPersonnelMembershipId() {
        return personnelMembershipId;
    }

    public Instant getOccurredAt() {
        return occurredAt;
    }
}

