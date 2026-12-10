package com.company.inventory.delivery.domain;

import com.company.inventory.common.domain.TenantScopedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "delivery_assignments")
public class DeliveryAssignmentEntity extends TenantScopedEntity {

    @Column(name = "delivery_id", nullable = false)
    private UUID deliveryId;

    @Column(name = "delivery_personnel_membership_id", nullable = false)
    private UUID deliveryPersonnelMembershipId;

    @Enumerated(EnumType.STRING)
    @Column(name = "assignment_status", nullable = false, length = 30)
    private AssignmentStatus assignmentStatus;

    @Column(name = "assigned_by_user_id")
    private UUID assignedByUserId;

    @Column(name = "assigned_at", nullable = false)
    private Instant assignedAt;

    @Column(name = "ended_at")
    private Instant endedAt;

    @Column(name = "notes", columnDefinition = "TEXT")
    private String notes;

    protected DeliveryAssignmentEntity() {
    }

    public DeliveryAssignmentEntity(
            UUID companyId,
            UUID deliveryId,
            UUID deliveryPersonnelMembershipId,
            UUID assignedByUserId,
            Instant assignedAt,
            String notes
    ) {
        assignCompanyId(companyId);
        this.deliveryId = Objects.requireNonNull(deliveryId, "deliveryId is required");
        this.deliveryPersonnelMembershipId = Objects.requireNonNull(
                deliveryPersonnelMembershipId,
                "deliveryPersonnelMembershipId is required"
        );
        this.assignmentStatus = AssignmentStatus.ACTIVE;
        this.assignedByUserId = assignedByUserId;
        this.assignedAt = assignedAt != null ? assignedAt : Instant.now();
        this.notes = notes;
    }

    public void markReassigned(Instant now) {
        if (this.assignmentStatus == AssignmentStatus.ACTIVE) {
            this.assignmentStatus = AssignmentStatus.REASSIGNED;
            this.endedAt = now != null ? now : Instant.now();
        }
    }

    public void markCompleted(Instant now) {
        if (this.assignmentStatus == AssignmentStatus.ACTIVE) {
            this.assignmentStatus = AssignmentStatus.COMPLETED;
            this.endedAt = now != null ? now : Instant.now();
        }
    }

    public void cancel(Instant now) {
        if (this.assignmentStatus == AssignmentStatus.ACTIVE) {
            this.assignmentStatus = AssignmentStatus.CANCELLED;
            this.endedAt = now != null ? now : Instant.now();
        }
    }

    public UUID getDeliveryId() {
        return deliveryId;
    }

    public UUID getDeliveryPersonnelMembershipId() {
        return deliveryPersonnelMembershipId;
    }

    public AssignmentStatus getAssignmentStatus() {
        return assignmentStatus;
    }

    public UUID getAssignedByUserId() {
        return assignedByUserId;
    }

    public Instant getAssignedAt() {
        return assignedAt;
    }

    public Instant getEndedAt() {
        return endedAt;
    }

    public String getNotes() {
        return notes;
    }
}

