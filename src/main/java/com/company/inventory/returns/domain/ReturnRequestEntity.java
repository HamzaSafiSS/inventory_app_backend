package com.company.inventory.returns.domain;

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
@Table(name = "return_requests")
public class ReturnRequestEntity extends TenantScopedEntity {

    @Column(name = "sales_order_id", nullable = false, updatable = false)
    private UUID salesOrderId;

    @Column(name = "customer_id", nullable = false, updatable = false)
    private UUID customerId;

    @Column(name = "return_number", nullable = false, length = 80, updatable = false)
    private String returnNumber;

    @Column(name = "order_number_snapshot", nullable = false, length = 80, updatable = false)
    private String orderNumberSnapshot;

    @Column(name = "customer_name_snapshot", nullable = false, length = 200, updatable = false)
    private String customerNameSnapshot;

    @Column(name = "return_reason", nullable = false, columnDefinition = "TEXT", updatable = false)
    private String returnReason;

    @Enumerated(EnumType.STRING)
    @Column(name = "return_status", nullable = false, length = 30)
    private ReturnStatus returnStatus;

    @Column(name = "currency", nullable = false, length = 3, updatable = false)
    private String currency;

    @Column(name = "requested_at", nullable = false, updatable = false)
    private Instant requestedAt;

    @Column(name = "requested_by", updatable = false)
    private UUID requestedBy;

    @Column(name = "approved_by_user_id")
    private UUID approvedByUserId;

    @Column(name = "approved_at")
    private Instant approvedAt;

    @Column(name = "rejected_by_user_id")
    private UUID rejectedByUserId;

    @Column(name = "rejected_at")
    private Instant rejectedAt;

    @Column(name = "rejection_reason", columnDefinition = "TEXT")
    private String rejectionReason;

    @Column(name = "completed_at")
    private Instant completedAt;

    @Column(name = "notes", columnDefinition = "TEXT")
    private String notes;

    protected ReturnRequestEntity() {
    }

    public ReturnRequestEntity(
            UUID companyId,
            UUID salesOrderId,
            UUID customerId,
            String returnNumber,
            String orderNumberSnapshot,
            String customerNameSnapshot,
            String returnReason,
            String currency,
            UUID requestedBy,
            String notes
    ) {
        assignCompanyId(companyId);
        this.salesOrderId = Objects.requireNonNull(salesOrderId, "salesOrderId is required");
        this.customerId = Objects.requireNonNull(customerId, "customerId is required");
        this.returnNumber = requireNonBlank(returnNumber, "returnNumber is required");
        this.orderNumberSnapshot = requireNonBlank(orderNumberSnapshot, "orderNumberSnapshot is required");
        this.customerNameSnapshot = requireNonBlank(customerNameSnapshot, "customerNameSnapshot is required");
        this.returnReason = requireNonBlank(returnReason, "returnReason is required");
        this.currency = currency != null ? currency : "ETB";
        this.returnStatus = ReturnStatus.REQUESTED;
        this.requestedAt = Instant.now();
        this.requestedBy = requestedBy;
        this.notes = notes;
    }

    public ReturnStatus approve(UUID userId, Instant now) {
        if (this.returnStatus != ReturnStatus.REQUESTED) {
            throw new BusinessRuleException(
                    "INVALID_RETURN_STATE",
                    "Only a REQUESTED return can be approved; current status is " + this.returnStatus
            );
        }
        this.returnStatus = ReturnStatus.APPROVED;
        this.approvedByUserId = userId;
        this.approvedAt = now != null ? now : Instant.now();
        return this.returnStatus;
    }

    public ReturnStatus reject(UUID userId, String reason, Instant now) {
        if (this.returnStatus == ReturnStatus.COMPLETED
                || this.returnStatus == ReturnStatus.INSPECTED
                || this.returnStatus == ReturnStatus.RECEIVED) {
            throw new ConflictException(
                    "RETURN_ALREADY_RECEIVED",
                    "Cannot reject a return that has already been received or inspected"
            );
        }
        if (this.returnStatus == ReturnStatus.REJECTED) {
            throw new ConflictException("RETURN_ALREADY_REJECTED", "Return is already rejected");
        }
        String validatedReason = requireNonBlank(reason, "A rejection reason is required");
        this.returnStatus = ReturnStatus.REJECTED;
        this.rejectedByUserId = userId;
        this.rejectedAt = now != null ? now : Instant.now();
        this.rejectionReason = validatedReason;
        return this.returnStatus;
    }

    public ReturnStatus markReceived() {
        if (this.returnStatus != ReturnStatus.APPROVED && this.returnStatus != ReturnStatus.RECEIVED) {
            throw new BusinessRuleException(
                    "INVALID_RETURN_STATE",
                    "Goods can only be received for an APPROVED return; current status is " + this.returnStatus
            );
        }
        this.returnStatus = ReturnStatus.RECEIVED;
        return this.returnStatus;
    }

    public ReturnStatus markInspected() {
        if (this.returnStatus != ReturnStatus.RECEIVED && this.returnStatus != ReturnStatus.INSPECTED) {
            throw new BusinessRuleException(
                    "INVALID_RETURN_STATE",
                    "Return must be RECEIVED before inspection can complete; current status is " + this.returnStatus
            );
        }
        this.returnStatus = ReturnStatus.INSPECTED;
        return this.returnStatus;
    }

    public ReturnStatus complete(Instant now) {
        if (this.returnStatus == ReturnStatus.REJECTED) {
            throw new BusinessRuleException("INVALID_RETURN_STATE", "A rejected return cannot be completed");
        }
        if (this.returnStatus == ReturnStatus.COMPLETED) {
            return this.returnStatus;
        }
        this.returnStatus = ReturnStatus.COMPLETED;
        this.completedAt = now != null ? now : Instant.now();
        return this.returnStatus;
    }

    public boolean isInspectable() {
        return this.returnStatus == ReturnStatus.APPROVED || this.returnStatus == ReturnStatus.RECEIVED;
    }

    public ReturnRequestEntity withAppendedNote(String note) {
        if (note == null || note.isBlank()) {
            return this;
        }
        this.notes = this.notes == null || this.notes.isBlank()
                ? note.trim()
                : this.notes + "\n" + note.trim();
        return this;
    }

    private static String requireNonBlank(String value, String message) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(message);
        }
        return value.trim();
    }

    public UUID getSalesOrderId() {
        return salesOrderId;
    }

    public UUID getCustomerId() {
        return customerId;
    }

    public String getReturnNumber() {
        return returnNumber;
    }

    public String getOrderNumberSnapshot() {
        return orderNumberSnapshot;
    }

    public String getCustomerNameSnapshot() {
        return customerNameSnapshot;
    }

    public String getReturnReason() {
        return returnReason;
    }

    public ReturnStatus getReturnStatus() {
        return returnStatus;
    }

    public String getCurrency() {
        return currency;
    }

    public Instant getRequestedAt() {
        return requestedAt;
    }

    public UUID getRequestedBy() {
        return requestedBy;
    }

    public UUID getApprovedByUserId() {
        return approvedByUserId;
    }

    public Instant getApprovedAt() {
        return approvedAt;
    }

    public UUID getRejectedByUserId() {
        return rejectedByUserId;
    }

    public Instant getRejectedAt() {
        return rejectedAt;
    }

    public String getRejectionReason() {
        return rejectionReason;
    }

    public Instant getCompletedAt() {
        return completedAt;
    }

    public String getNotes() {
        return notes;
    }
}
