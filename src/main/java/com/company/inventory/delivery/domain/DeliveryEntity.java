package com.company.inventory.delivery.domain;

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
@Table(name = "deliveries")
public class DeliveryEntity extends TenantScopedEntity {

    @Column(name = "delivery_number", nullable = false, length = 80)
    private String deliveryNumber;

    @Column(name = "tracking_number", nullable = false, length = 80)
    private String trackingNumber;

    @Column(name = "sales_order_id", nullable = false)
    private UUID salesOrderId;

    @Column(name = "fulfillment_id", nullable = false)
    private UUID fulfillmentId;

    @Column(name = "warehouse_id", nullable = false)
    private UUID warehouseId;

    @Column(name = "customer_id", nullable = false)
    private UUID customerId;

    @Column(name = "customer_name_snapshot", nullable = false, length = 200)
    private String customerNameSnapshot;

    @Column(name = "customer_phone_snapshot", length = 50)
    private String customerPhoneSnapshot;

    @Column(name = "delivery_address_snapshot", columnDefinition = "TEXT")
    private String deliveryAddressSnapshot;

    @Enumerated(EnumType.STRING)
    @Column(name = "delivery_status", nullable = false, length = 30)
    private DeliveryStatus deliveryStatus;

    @Column(name = "assigned_personnel_membership_id")
    private UUID assignedPersonnelMembershipId;

    @Column(name = "scheduled_at")
    private Instant scheduledAt;

    @Column(name = "started_at")
    private Instant startedAt;

    @Column(name = "delivered_at")
    private Instant deliveredAt;

    @Column(name = "failed_at")
    private Instant failedAt;

    @Column(name = "failure_reason", columnDefinition = "TEXT")
    private String failureReason;

    @Column(name = "notes", columnDefinition = "TEXT")
    private String notes;

    @Column(name = "created_by_user_id")
    private UUID createdByUserId;

    protected DeliveryEntity() {
    }

    public DeliveryEntity(
            UUID companyId,
            String deliveryNumber,
            String trackingNumber,
            UUID salesOrderId,
            UUID fulfillmentId,
            UUID warehouseId,
            UUID customerId,
            String customerNameSnapshot,
            String customerPhoneSnapshot,
            String deliveryAddressSnapshot,
            Instant scheduledAt,
            String notes,
            UUID createdByUserId
    ) {
        assignCompanyId(companyId);
        this.deliveryNumber = requireNonBlank(deliveryNumber, "deliveryNumber is required");
        this.trackingNumber = requireNonBlank(trackingNumber, "trackingNumber is required");
        this.salesOrderId = Objects.requireNonNull(salesOrderId, "salesOrderId is required");
        this.fulfillmentId = Objects.requireNonNull(fulfillmentId, "fulfillmentId is required");
        this.warehouseId = Objects.requireNonNull(warehouseId, "warehouseId is required");
        this.customerId = Objects.requireNonNull(customerId, "customerId is required");
        this.customerNameSnapshot = requireNonBlank(customerNameSnapshot, "customerNameSnapshot is required");
        this.customerPhoneSnapshot = customerPhoneSnapshot;
        this.deliveryAddressSnapshot = deliveryAddressSnapshot;
        this.deliveryStatus = DeliveryStatus.PENDING;
        this.scheduledAt = scheduledAt;
        this.notes = notes;
        this.createdByUserId = createdByUserId;
    }

    public DeliveryStatus assignPersonnel(UUID personnelMembershipId, Instant scheduledAt, String notes) {
        Objects.requireNonNull(personnelMembershipId, "personnelMembershipId is required");
        if (this.deliveryStatus == DeliveryStatus.DELIVERED
                || this.deliveryStatus == DeliveryStatus.RETURNED_TO_SENDER) {
            throw new ConflictException(
                    "DELIVERY_TERMINAL_STATE",
                    "Cannot assign or reassign a delivery in terminal status: " + this.deliveryStatus
            );
        }
        DeliveryStatus previous = this.deliveryStatus;
        this.assignedPersonnelMembershipId = personnelMembershipId;
        this.deliveryStatus = DeliveryStatus.ASSIGNED;
        if (scheduledAt != null) {
            this.scheduledAt = scheduledAt;
        }
        if (notes != null && !notes.isBlank()) {
            this.notes = appendNote(this.notes, notes);
        }
        return previous;
    }

    public DeliveryStatus startTransit(DeliveryStatus requestedStage, Instant now, String notes) {
        if (this.assignedPersonnelMembershipId == null) {
            throw new BusinessRuleException(
                    "DELIVERY_NOT_ASSIGNED",
                    "Delivery " + this.deliveryNumber + " must have assigned delivery personnel before starting transit"
            );
        }
        if (this.deliveryStatus == DeliveryStatus.DELIVERED) {
            throw new ConflictException(
                    "DELIVERY_ALREADY_COMPLETED",
                    "Delivery " + this.deliveryNumber + " has already been delivered"
            );
        }
        if (this.deliveryStatus == DeliveryStatus.RETURNED_TO_SENDER) {
            throw new BusinessRuleException(
                    "INVALID_DELIVERY_STATE",
                    "Cannot start transit for a returned-to-sender shipment"
            );
        }
        DeliveryStatus target = requestedStage != null ? requestedStage : DeliveryStatus.IN_TRANSIT;
        if (target != DeliveryStatus.READY_FOR_DELIVERY
                && target != DeliveryStatus.IN_TRANSIT
                && target != DeliveryStatus.OUT_FOR_DELIVERY) {
            throw new BusinessRuleException(
                    "INVALID_DELIVERY_TRANSIT_TARGET",
                    "Invalid transit status target: " + target
            );
        }
        if (this.deliveryStatus == DeliveryStatus.PENDING) {
            throw new BusinessRuleException(
                    "DELIVERY_NOT_ASSIGNED",
                    "Delivery " + this.deliveryNumber + " must be assigned before starting delivery"
            );
        }
        DeliveryStatus previous = this.deliveryStatus;
        Instant effectiveNow = now != null ? now : Instant.now();
        this.deliveryStatus = target;
        if (this.startedAt == null && (target == DeliveryStatus.IN_TRANSIT || target == DeliveryStatus.OUT_FOR_DELIVERY)) {
            this.startedAt = effectiveNow;
        }
        if (notes != null && !notes.isBlank()) {
            this.notes = appendNote(this.notes, notes);
        }
        return previous;
    }

    public DeliveryStatus recordAttempt(boolean markAsFailed, String failureReason, Instant now) {
        if (this.deliveryStatus == DeliveryStatus.DELIVERED) {
            throw new ConflictException(
                    "DELIVERY_ALREADY_COMPLETED",
                    "Delivery " + this.deliveryNumber + " is already completed"
            );
        }
        if (this.deliveryStatus == DeliveryStatus.RETURNED_TO_SENDER) {
            throw new BusinessRuleException(
                    "INVALID_DELIVERY_STATE",
                    "Cannot record attempt on shipment returned to sender"
            );
        }
        if (this.deliveryStatus == DeliveryStatus.PENDING || this.assignedPersonnelMembershipId == null) {
            throw new BusinessRuleException(
                    "DELIVERY_NOT_STARTED",
                    "Delivery must be assigned and started before recording delivery attempts"
            );
        }
        DeliveryStatus previous = this.deliveryStatus;
        if (markAsFailed) {
            this.deliveryStatus = DeliveryStatus.FAILED;
            this.failedAt = now != null ? now : Instant.now();
            this.failureReason = requireNonBlankReason(failureReason);
        } else {
            this.deliveryStatus = DeliveryStatus.ATTEMPTED;
        }
        return previous;
    }

    public DeliveryStatus completeDelivery(Instant now, String notes) {
        if (this.deliveryStatus == DeliveryStatus.DELIVERED) {
            throw new ConflictException(
                    "DELIVERY_ALREADY_COMPLETED",
                    "Delivery " + this.deliveryNumber + " has already been completed"
            );
        }
        if (this.assignedPersonnelMembershipId == null || this.deliveryStatus == DeliveryStatus.PENDING) {
            throw new BusinessRuleException(
                    "DELIVERY_NOT_ASSIGNED",
                    "Delivery must be assigned before completion"
            );
        }
        if (this.deliveryStatus == DeliveryStatus.FAILED
                || this.deliveryStatus == DeliveryStatus.RETURNED_TO_SENDER) {
            throw new BusinessRuleException(
                    "INVALID_DELIVERY_STATE",
                    "Cannot complete delivery in status " + this.deliveryStatus + "; re-assign or restart delivery first"
            );
        }
        DeliveryStatus previous = this.deliveryStatus;
        Instant effectiveNow = now != null ? now : Instant.now();
        this.deliveryStatus = DeliveryStatus.DELIVERED;
        if (this.startedAt == null) {
            this.startedAt = effectiveNow;
        }
        this.deliveredAt = effectiveNow;
        if (notes != null && !notes.isBlank()) {
            this.notes = appendNote(this.notes, notes);
        }
        return previous;
    }

    public DeliveryStatus failDelivery(String reason, boolean returnedToSender, Instant now, String notes) {
        if (this.deliveryStatus == DeliveryStatus.DELIVERED) {
            throw new ConflictException(
                    "DELIVERY_ALREADY_COMPLETED",
                    "Cannot mark an already delivered shipment as failed"
            );
        }
        if (this.deliveryStatus == DeliveryStatus.RETURNED_TO_SENDER) {
            throw new BusinessRuleException(
                    "INVALID_DELIVERY_STATE",
                    "Delivery is already returned to sender"
            );
        }
        String cleanReason = requireNonBlankReason(reason);
        DeliveryStatus previous = this.deliveryStatus;
        Instant effectiveNow = now != null ? now : Instant.now();
        this.deliveryStatus = returnedToSender ? DeliveryStatus.RETURNED_TO_SENDER : DeliveryStatus.FAILED;
        this.failedAt = effectiveNow;
        this.failureReason = cleanReason;
        if (notes != null && !notes.isBlank()) {
            this.notes = appendNote(this.notes, notes);
        }
        return previous;
    }

    private static String requireNonBlankReason(String reason) {
        if (reason == null || reason.isBlank()) {
            throw new BusinessRuleException(
                    "FAILURE_REASON_REQUIRED",
                    "A non-blank failure reason is required"
            );
        }
        return reason.trim();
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

    public String getDeliveryNumber() {
        return deliveryNumber;
    }

    public String getTrackingNumber() {
        return trackingNumber;
    }

    public UUID getSalesOrderId() {
        return salesOrderId;
    }

    public UUID getFulfillmentId() {
        return fulfillmentId;
    }

    public UUID getWarehouseId() {
        return warehouseId;
    }

    public UUID getCustomerId() {
        return customerId;
    }

    public String getCustomerNameSnapshot() {
        return customerNameSnapshot;
    }

    public String getCustomerPhoneSnapshot() {
        return customerPhoneSnapshot;
    }

    public String getDeliveryAddressSnapshot() {
        return deliveryAddressSnapshot;
    }

    public DeliveryStatus getDeliveryStatus() {
        return deliveryStatus;
    }

    public UUID getAssignedPersonnelMembershipId() {
        return assignedPersonnelMembershipId;
    }

    public Instant getScheduledAt() {
        return scheduledAt;
    }

    public Instant getStartedAt() {
        return startedAt;
    }

    public Instant getDeliveredAt() {
        return deliveredAt;
    }

    public Instant getFailedAt() {
        return failedAt;
    }

    public String getFailureReason() {
        return failureReason;
    }

    public String getNotes() {
        return notes;
    }

    public UUID getCreatedByUserId() {
        return createdByUserId;
    }
}

