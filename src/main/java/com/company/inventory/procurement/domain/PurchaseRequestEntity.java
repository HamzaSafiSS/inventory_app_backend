package com.company.inventory.procurement.domain;

import com.company.inventory.common.domain.TenantScopedEntity;
import com.company.inventory.common.exception.BusinessRuleException;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "purchase_requests")
public class PurchaseRequestEntity extends TenantScopedEntity {

    @Column(name = "request_number", nullable = false, length = 80)
    private String requestNumber;

    @Column(name = "warehouse_id", nullable = false)
    private UUID warehouseId;

    @Column(name = "title", nullable = false, length = 200)
    private String title;

    @Column(name = "justification", columnDefinition = "TEXT")
    private String justification;

    @Column(name = "needed_by_date")
    private LocalDate neededByDate;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private PurchaseRequestStatus status;

    @Column(name = "requested_by_user_id")
    private UUID requestedByUserId;

    @Column(name = "submitted_at")
    private Instant submittedAt;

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

    @Column(name = "cancelled_by_user_id")
    private UUID cancelledByUserId;

    @Column(name = "cancelled_at")
    private Instant cancelledAt;

    @Column(name = "cancellation_reason", columnDefinition = "TEXT")
    private String cancellationReason;

    protected PurchaseRequestEntity() {
    }

    public PurchaseRequestEntity(
            UUID companyId,
            String requestNumber,
            UUID warehouseId,
            String title,
            String justification,
            LocalDate neededByDate,
            UUID requestedByUserId
    ) {
        assignCompanyId(companyId);
        this.requestNumber = Objects.requireNonNull(requestNumber, "requestNumber is required").trim();
        this.warehouseId = Objects.requireNonNull(warehouseId, "warehouseId is required");
        this.title = Objects.requireNonNull(title, "title is required").trim();
        this.justification = justification;
        this.neededByDate = neededByDate;
        this.requestedByUserId = requestedByUserId;
        this.status = PurchaseRequestStatus.DRAFT;
    }

    public void submit(Instant now) {
        if (this.status != PurchaseRequestStatus.DRAFT) {
            throw new BusinessRuleException(
                    "INVALID_PURCHASE_REQUEST_TRANSITION",
                    "Only DRAFT purchase requests can be submitted"
            );
        }
        this.status = PurchaseRequestStatus.PENDING_APPROVAL;
        this.submittedAt = now;
    }

    public void approve(UUID actorUserId, boolean allowSelfApproval, Instant now) {
        if (this.status != PurchaseRequestStatus.PENDING_APPROVAL) {
            throw new BusinessRuleException(
                    "INVALID_PURCHASE_REQUEST_TRANSITION",
                    "Only PENDING_APPROVAL purchase requests can be approved"
            );
        }
        if (!allowSelfApproval && this.requestedByUserId != null && this.requestedByUserId.equals(actorUserId)) {
            throw new BusinessRuleException(
                    "SELF_APPROVAL_NOT_ALLOWED",
                    "Purchase request requester cannot approve their own request under company procurement policy"
            );
        }
        this.status = PurchaseRequestStatus.APPROVED;
        this.approvedByUserId = actorUserId;
        this.approvedAt = now;
    }

    public void autoApprove(Instant now) {
        if (this.status != PurchaseRequestStatus.DRAFT) {
            throw new BusinessRuleException(
                    "INVALID_PURCHASE_REQUEST_TRANSITION",
                    "Only DRAFT purchase requests can be submitted"
            );
        }
        this.submittedAt = now;
        this.approvedAt = now;
        this.status = PurchaseRequestStatus.APPROVED;
    }

    public void reject(UUID actorUserId, String reason, Instant now) {
        if (this.status != PurchaseRequestStatus.PENDING_APPROVAL) {
            throw new BusinessRuleException(
                    "INVALID_PURCHASE_REQUEST_TRANSITION",
                    "Only PENDING_APPROVAL purchase requests can be rejected"
            );
        }
        this.status = PurchaseRequestStatus.REJECTED;
        this.rejectedByUserId = actorUserId;
        this.rejectedAt = now;
        this.rejectionReason = reason;
    }

    public void cancel(UUID actorUserId, String reason, Instant now) {
        if (this.status != PurchaseRequestStatus.DRAFT && this.status != PurchaseRequestStatus.PENDING_APPROVAL) {
            throw new BusinessRuleException(
                    "INVALID_PURCHASE_REQUEST_TRANSITION",
                    "Only DRAFT or PENDING_APPROVAL purchase requests can be cancelled"
            );
        }
        this.status = PurchaseRequestStatus.CANCELLED;
        this.cancelledByUserId = actorUserId;
        this.cancelledAt = now;
        this.cancellationReason = reason;
    }

    public void applyConversionProgress(boolean allItemsFullyConverted) {
        if (this.status != PurchaseRequestStatus.APPROVED && this.status != PurchaseRequestStatus.PARTIALLY_CONVERTED) {
            throw new BusinessRuleException(
                    "PURCHASE_REQUEST_NOT_CONVERTIBLE",
                    "Only APPROVED or PARTIALLY_CONVERTED purchase requests can be converted to purchase orders"
            );
        }
        this.status = allItemsFullyConverted
                ? PurchaseRequestStatus.CONVERTED
                : PurchaseRequestStatus.PARTIALLY_CONVERTED;
    }

    public String getRequestNumber() {
        return requestNumber;
    }

    public UUID getWarehouseId() {
        return warehouseId;
    }

    public String getTitle() {
        return title;
    }

    public String getJustification() {
        return justification;
    }

    public LocalDate getNeededByDate() {
        return neededByDate;
    }

    public PurchaseRequestStatus getStatus() {
        return status;
    }

    public UUID getRequestedByUserId() {
        return requestedByUserId;
    }

    public Instant getSubmittedAt() {
        return submittedAt;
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

    public UUID getCancelledByUserId() {
        return cancelledByUserId;
    }

    public Instant getCancelledAt() {
        return cancelledAt;
    }

    public String getCancellationReason() {
        return cancellationReason;
    }
}

