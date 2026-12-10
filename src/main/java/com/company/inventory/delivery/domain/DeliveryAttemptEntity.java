package com.company.inventory.delivery.domain;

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
@Table(name = "delivery_attempts")
public class DeliveryAttemptEntity extends TenantScopedEntity {

    @Column(name = "delivery_id", nullable = false)
    private UUID deliveryId;

    @Column(name = "attempt_number", nullable = false)
    private int attemptNumber;

    @Enumerated(EnumType.STRING)
    @Column(name = "attempt_status", nullable = false, length = 30)
    private AttemptStatus attemptStatus;

    @Column(name = "attempted_at", nullable = false)
    private Instant attemptedAt;

    @Column(name = "personnel_membership_id")
    private UUID personnelMembershipId;

    @Column(name = "failure_reason", columnDefinition = "TEXT")
    private String failureReason;

    @Column(name = "notes", columnDefinition = "TEXT")
    private String notes;

    @Column(name = "next_attempt_at")
    private Instant nextAttemptAt;

    @Column(name = "recorded_by_user_id")
    private UUID recordedByUserId;

    protected DeliveryAttemptEntity() {
    }

    public DeliveryAttemptEntity(
            UUID companyId,
            UUID deliveryId,
            int attemptNumber,
            AttemptStatus attemptStatus,
            Instant attemptedAt,
            UUID personnelMembershipId,
            String failureReason,
            String notes,
            Instant nextAttemptAt,
            UUID recordedByUserId
    ) {
        assignCompanyId(companyId);
        this.deliveryId = Objects.requireNonNull(deliveryId, "deliveryId is required");
        if (attemptNumber <= 0) {
            throw new BusinessRuleException("INVALID_ATTEMPT_NUMBER", "attemptNumber must be positive");
        }
        this.attemptNumber = attemptNumber;
        this.attemptStatus = Objects.requireNonNull(attemptStatus, "attemptStatus is required");
        if (this.attemptStatus != AttemptStatus.SUCCEEDED
                && (failureReason == null || failureReason.isBlank())) {
            throw new BusinessRuleException(
                    "FAILURE_REASON_REQUIRED",
                    "Unsuccessful delivery attempts must record a failure reason"
            );
        }
        this.attemptedAt = attemptedAt != null ? attemptedAt : Instant.now();
        this.personnelMembershipId = personnelMembershipId;
        this.failureReason = failureReason != null ? failureReason.trim() : null;
        this.notes = notes;
        this.nextAttemptAt = nextAttemptAt;
        this.recordedByUserId = recordedByUserId;
    }

    public UUID getDeliveryId() {
        return deliveryId;
    }

    public int getAttemptNumber() {
        return attemptNumber;
    }

    public AttemptStatus getAttemptStatus() {
        return attemptStatus;
    }

    public Instant getAttemptedAt() {
        return attemptedAt;
    }

    public UUID getPersonnelMembershipId() {
        return personnelMembershipId;
    }

    public String getFailureReason() {
        return failureReason;
    }

    public String getNotes() {
        return notes;
    }

    public Instant getNextAttemptAt() {
        return nextAttemptAt;
    }

    public UUID getRecordedByUserId() {
        return recordedByUserId;
    }
}

