package com.company.inventory.fulfillment.domain;

import com.company.inventory.common.domain.TenantScopedEntity;
import com.company.inventory.common.exception.BusinessRuleException;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "picking_tasks")
public class PickingTaskEntity extends TenantScopedEntity {

    @Column(name = "fulfillment_id", nullable = false)
    private UUID fulfillmentId;

    @Column(name = "assigned_to_user_id")
    private UUID assignedToUserId;

    @Enumerated(EnumType.STRING)
    @Column(name = "picking_status", nullable = false, length = 30)
    private PickingTaskStatus pickingStatus;

    @Column(name = "started_by_user_id")
    private UUID startedByUserId;

    @Column(name = "started_at")
    private Instant startedAt;

    @Column(name = "completed_by_user_id")
    private UUID completedByUserId;

    @Column(name = "completed_at")
    private Instant completedAt;

    @Column(name = "verified_by_user_id")
    private UUID verifiedByUserId;

    @Column(name = "verified_at")
    private Instant verifiedAt;

    @Column(name = "notes", columnDefinition = "TEXT")
    private String notes;

    protected PickingTaskEntity() {
    }

    public PickingTaskEntity(
            UUID companyId,
            UUID fulfillmentId,
            UUID assignedToUserId,
            String notes
    ) {
        assignCompanyId(companyId);
        this.fulfillmentId = Objects.requireNonNull(fulfillmentId, "fulfillmentId is required");
        this.assignedToUserId = assignedToUserId;
        this.pickingStatus = PickingTaskStatus.PENDING;
        this.notes = notes;
    }

    public void start(UUID actorUserId, UUID assignedToUserId, Instant now, String notes) {
        if (this.pickingStatus != PickingTaskStatus.PENDING) {
            throw new BusinessRuleException(
                    "INVALID_PICKING_TASK_STATE",
                    "Picking task can only start from PENDING, current status: " + this.pickingStatus
            );
        }
        this.pickingStatus = PickingTaskStatus.IN_PROGRESS;
        if (assignedToUserId != null) {
            this.assignedToUserId = assignedToUserId;
        }
        this.startedByUserId = actorUserId;
        this.startedAt = now != null ? now : Instant.now();
        if (notes != null && !notes.isBlank()) {
            this.notes = notes.trim();
        }
    }

    public void complete(
            boolean hasPickedItems,
            boolean hasShortage,
            UUID actorUserId,
            UUID verifiedByUserId,
            Instant now,
            String notes
    ) {
        if (this.pickingStatus != PickingTaskStatus.IN_PROGRESS) {
            throw new BusinessRuleException(
                    "INVALID_PICKING_TASK_STATE",
                    "Picking task must be IN_PROGRESS to complete, current status: " + this.pickingStatus
            );
        }
        Instant effectiveNow = now != null ? now : Instant.now();
        if (!hasPickedItems) {
            this.pickingStatus = PickingTaskStatus.FAILED;
        } else if (hasShortage) {
            this.pickingStatus = PickingTaskStatus.PARTIAL_SHORTAGE;
        } else {
            this.pickingStatus = PickingTaskStatus.COMPLETED;
        }
        this.completedByUserId = actorUserId;
        this.completedAt = effectiveNow;
        if (verifiedByUserId != null) {
            this.verifiedByUserId = verifiedByUserId;
            this.verifiedAt = effectiveNow;
        }
        if (notes != null && !notes.isBlank()) {
            this.notes = notes.trim();
        }
    }

    public void fail(String notes) {
        if (this.pickingStatus == PickingTaskStatus.FAILED || this.pickingStatus == PickingTaskStatus.CANCELLED) {
            return;
        }
        this.pickingStatus = PickingTaskStatus.FAILED;
        if (notes != null && !notes.isBlank()) {
            this.notes = notes.trim();
        }
    }

    public void cancel(String notes) {
        if (this.pickingStatus == PickingTaskStatus.FAILED || this.pickingStatus == PickingTaskStatus.CANCELLED) {
            return;
        }
        this.pickingStatus = PickingTaskStatus.CANCELLED;
        if (notes != null && !notes.isBlank()) {
            this.notes = notes.trim();
        }
    }

    public UUID getFulfillmentId() {
        return fulfillmentId;
    }

    public UUID getAssignedToUserId() {
        return assignedToUserId;
    }

    public PickingTaskStatus getPickingStatus() {
        return pickingStatus;
    }

    public UUID getStartedByUserId() {
        return startedByUserId;
    }

    public Instant getStartedAt() {
        return startedAt;
    }

    public UUID getCompletedByUserId() {
        return completedByUserId;
    }

    public Instant getCompletedAt() {
        return completedAt;
    }

    public UUID getVerifiedByUserId() {
        return verifiedByUserId;
    }

    public Instant getVerifiedAt() {
        return verifiedAt;
    }

    public String getNotes() {
        return notes;
    }
}

