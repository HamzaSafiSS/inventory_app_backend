package com.company.inventory.fulfillment.domain;

import com.company.inventory.common.domain.TenantScopedEntity;
import com.company.inventory.common.exception.BusinessRuleException;
import com.company.inventory.common.exception.ConflictException;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "fulfillments")
public class FulfillmentEntity extends TenantScopedEntity {

    @Column(name = "fulfillment_number", nullable = false, length = 80)
    private String fulfillmentNumber;

    @Column(name = "sales_order_id", nullable = false)
    private UUID salesOrderId;

    @Column(name = "warehouse_id", nullable = false)
    private UUID warehouseId;

    @Column(name = "reservation_id")
    private UUID reservationId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private FulfillmentStatus status;

    @Column(name = "assigned_to_user_id")
    private UUID assignedToUserId;

    @Column(name = "created_by_user_id")
    private UUID createdByUserId;

    @Column(name = "ready_for_dispatch_by_user_id")
    private UUID readyForDispatchByUserId;

    @Column(name = "ready_for_dispatch_at")
    private Instant readyForDispatchAt;

    @Column(name = "dispatched_at")
    private Instant dispatchedAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    @Column(name = "failure_reason", columnDefinition = "TEXT")
    private String failureReason;

    @Column(name = "notes", columnDefinition = "TEXT")
    private String notes;

    protected FulfillmentEntity() {
    }

    public FulfillmentEntity(
            UUID companyId,
            String fulfillmentNumber,
            UUID salesOrderId,
            UUID warehouseId,
            UUID reservationId,
            UUID assignedToUserId,
            UUID createdByUserId,
            String notes
    ) {
        assignCompanyId(companyId);
        this.fulfillmentNumber = requireNonBlank(fulfillmentNumber, "fulfillmentNumber is required");
        this.salesOrderId = Objects.requireNonNull(salesOrderId, "salesOrderId is required");
        this.warehouseId = Objects.requireNonNull(warehouseId, "warehouseId is required");
        this.reservationId = reservationId;
        this.status = FulfillmentStatus.PENDING;
        this.assignedToUserId = assignedToUserId;
        this.createdByUserId = createdByUserId;
        this.notes = notes;
    }

    public FulfillmentStatus startPicking(UUID assignedToUserId) {
        if (this.status != FulfillmentStatus.PENDING) {
            throw new BusinessRuleException(
                    "INVALID_FULFILLMENT_STATE",
                    "Picking can only start when fulfillment is PENDING, current status: " + this.status
            );
        }
        FulfillmentStatus previous = this.status;
        this.status = FulfillmentStatus.PICKING;
        if (assignedToUserId != null) {
            this.assignedToUserId = assignedToUserId;
        }
        return previous;
    }

    public FulfillmentStatus completePicking(boolean hasPickedItems, String failureReason, Instant now) {
        if (this.status != FulfillmentStatus.PICKING) {
            throw new BusinessRuleException(
                    "INVALID_FULFILLMENT_STATE",
                    "Picking can only be completed when fulfillment is PICKING, current status: " + this.status
            );
        }
        FulfillmentStatus previous = this.status;
        if (hasPickedItems) {
            this.status = FulfillmentStatus.PICKED;
        } else {
            this.status = FulfillmentStatus.FAILED;
            this.failureReason = failureReason != null ? failureReason : "Zero quantity picked";
            this.completedAt = now != null ? now : Instant.now();
        }
        return previous;
    }

    public FulfillmentStatus recordPacking(boolean completedPacking, String discrepancyNotes) {
        if (this.status != FulfillmentStatus.PICKED && this.status != FulfillmentStatus.PACKING) {
            throw new BusinessRuleException(
                    "INVALID_FULFILLMENT_STATE",
                    "Packing requires fulfillment to be PICKED or PACKING, current status: " + this.status
            );
        }
        FulfillmentStatus previous = this.status;
        this.status = completedPacking ? FulfillmentStatus.PACKED : FulfillmentStatus.PACKING;
        if (discrepancyNotes != null && !discrepancyNotes.isBlank()) {
            this.notes = appendNote(this.notes, discrepancyNotes);
        }
        return previous;
    }

    public FulfillmentStatus markReadyForDispatch(UUID actorUserId, Instant now) {
        if (this.status != FulfillmentStatus.PACKED) {
            throw new BusinessRuleException(
                    "INVALID_FULFILLMENT_STATE",
                    "Fulfillment must be PACKED before marking READY_FOR_DISPATCH, current status: " + this.status
            );
        }
        FulfillmentStatus previous = this.status;
        Instant effectiveNow = now != null ? now : Instant.now();
        this.status = FulfillmentStatus.READY_FOR_DISPATCH;
        this.readyForDispatchByUserId = actorUserId;
        this.readyForDispatchAt = effectiveNow;
        return previous;
    }

    public FulfillmentStatus dispatch(Instant now) {
        if (this.status == FulfillmentStatus.DISPATCHED) {
            throw new ConflictException(
                    "ALREADY_DISPATCHED",
                    "Fulfillment " + this.fulfillmentNumber + " has already been dispatched"
            );
        }
        if (this.status != FulfillmentStatus.PACKED && this.status != FulfillmentStatus.READY_FOR_DISPATCH) {
            throw new BusinessRuleException(
                    "FULFILLMENT_NOT_READY_FOR_DISPATCH",
                    "Fulfillment must be PACKED or READY_FOR_DISPATCH before dispatch, current status: " + this.status
            );
        }
        FulfillmentStatus previous = this.status;
        Instant effectiveNow = now != null ? now : Instant.now();
        this.status = FulfillmentStatus.DISPATCHED;
        this.dispatchedAt = effectiveNow;
        this.completedAt = effectiveNow;
        return previous;
    }

    public FulfillmentStatus fail(String reason, Instant now) {
        if (this.status == FulfillmentStatus.DISPATCHED) {
            throw new ConflictException(
                    "ALREADY_DISPATCHED",
                    "Cannot fail fulfillment " + this.fulfillmentNumber + " because it is already dispatched"
            );
        }
        if (this.status == FulfillmentStatus.CANCELLED || this.status == FulfillmentStatus.FAILED) {
            throw new BusinessRuleException(
                    "INVALID_FULFILLMENT_STATE",
                    "Fulfillment is already in terminal state: " + this.status
            );
        }
        FulfillmentStatus previous = this.status;
        this.status = FulfillmentStatus.FAILED;
        this.failureReason = requireNonBlank(reason, "Failure reason is required");
        this.completedAt = now != null ? now : Instant.now();
        return previous;
    }

    public FulfillmentStatus cancel(String reason, Instant now) {
        if (this.status == FulfillmentStatus.DISPATCHED) {
            throw new ConflictException(
                    "ALREADY_DISPATCHED",
                    "Cannot cancel fulfillment " + this.fulfillmentNumber + " because it is already dispatched"
            );
        }
        if (this.status == FulfillmentStatus.CANCELLED || this.status == FulfillmentStatus.FAILED) {
            throw new BusinessRuleException(
                    "INVALID_FULFILLMENT_STATE",
                    "Fulfillment is already in terminal state: " + this.status
            );
        }
        FulfillmentStatus previous = this.status;
        this.status = FulfillmentStatus.CANCELLED;
        this.failureReason = requireNonBlank(reason, "Cancellation reason is required");
        this.completedAt = now != null ? now : Instant.now();
        return previous;
    }

    private static String appendNote(String existing, String addition) {
        if (existing == null || existing.isBlank()) {
            return addition.trim();
        }
        return existing + "\n" + addition.trim();
    }

    private static String requireNonBlank(String value, String message) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(message);
        }
        return value.trim();
    }

    public String getFulfillmentNumber() {
        return fulfillmentNumber;
    }

    public UUID getSalesOrderId() {
        return salesOrderId;
    }

    public UUID getWarehouseId() {
        return warehouseId;
    }

    public UUID getReservationId() {
        return reservationId;
    }

    public FulfillmentStatus getStatus() {
        return status;
    }

    public UUID getAssignedToUserId() {
        return assignedToUserId;
    }

    public UUID getCreatedByUserId() {
        return createdByUserId;
    }

    public UUID getReadyForDispatchByUserId() {
        return readyForDispatchByUserId;
    }

    public Instant getReadyForDispatchAt() {
        return readyForDispatchAt;
    }

    public Instant getDispatchedAt() {
        return dispatchedAt;
    }

    public Instant getCompletedAt() {
        return completedAt;
    }

    public String getFailureReason() {
        return failureReason;
    }

    public String getNotes() {
        return notes;
    }
}

