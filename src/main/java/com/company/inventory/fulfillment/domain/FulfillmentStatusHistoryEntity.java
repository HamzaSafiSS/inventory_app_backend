package com.company.inventory.fulfillment.domain;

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
@Table(name = "fulfillment_status_history")
public class FulfillmentStatusHistoryEntity extends AppendOnlyEntity {

    @Column(name = "company_id", nullable = false, updatable = false)
    private UUID companyId;

    @Column(name = "fulfillment_id", nullable = false, updatable = false)
    private UUID fulfillmentId;

    @Enumerated(EnumType.STRING)
    @Column(name = "from_status", updatable = false, length = 30)
    private FulfillmentStatus fromStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "to_status", nullable = false, updatable = false, length = 30)
    private FulfillmentStatus toStatus;

    @Column(name = "reason", updatable = false, columnDefinition = "TEXT")
    private String reason;

    @Column(name = "actor_user_id", updatable = false)
    private UUID actorUserId;

    @Column(name = "actor_type", nullable = false, updatable = false, length = 30)
    private String actorType;

    @Column(name = "occurred_at", nullable = false, updatable = false)
    private Instant occurredAt;

    protected FulfillmentStatusHistoryEntity() {
    }

    public FulfillmentStatusHistoryEntity(
            UUID companyId,
            UUID fulfillmentId,
            FulfillmentStatus fromStatus,
            FulfillmentStatus toStatus,
            String reason,
            UUID actorUserId,
            String actorType,
            Instant occurredAt
    ) {
        this.companyId = Objects.requireNonNull(companyId, "companyId is required");
        this.fulfillmentId = Objects.requireNonNull(fulfillmentId, "fulfillmentId is required");
        this.fromStatus = fromStatus;
        this.toStatus = Objects.requireNonNull(toStatus, "toStatus is required");
        this.reason = reason;
        this.actorUserId = actorUserId;
        this.actorType = actorType != null ? actorType : "INTERNAL_USER";
        this.occurredAt = occurredAt != null ? occurredAt : Instant.now();
    }

    public UUID getCompanyId() {
        return companyId;
    }

    public UUID getFulfillmentId() {
        return fulfillmentId;
    }

    public FulfillmentStatus getFromStatus() {
        return fromStatus;
    }

    public FulfillmentStatus getToStatus() {
        return toStatus;
    }

    public String getReason() {
        return reason;
    }

    public UUID getActorUserId() {
        return actorUserId;
    }

    public String getActorType() {
        return actorType;
    }

    public Instant getOccurredAt() {
        return occurredAt;
    }
}

