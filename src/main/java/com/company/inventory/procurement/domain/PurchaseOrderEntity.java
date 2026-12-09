package com.company.inventory.procurement.domain;

import com.company.inventory.common.domain.MoneyConstants;
import com.company.inventory.common.domain.TenantScopedEntity;
import com.company.inventory.common.exception.BusinessRuleException;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "purchase_orders")
public class PurchaseOrderEntity extends TenantScopedEntity {

    @Column(name = "po_number", nullable = false, length = 80)
    private String poNumber;

    @Column(name = "supplier_id", nullable = false)
    private UUID supplierId;

    @Column(name = "warehouse_id", nullable = false)
    private UUID warehouseId;

    @Column(name = "purchase_request_id")
    private UUID purchaseRequestId;

    @Column(name = "supplier_code_snapshot", length = 50)
    private String supplierCodeSnapshot;

    @Column(name = "supplier_name_snapshot", nullable = false, length = 200)
    private String supplierNameSnapshot;

    @Column(name = "currency", nullable = false, length = 3)
    private String currency;

    @Column(
            name = "subtotal_amount",
            nullable = false,
            precision = MoneyConstants.DATABASE_PRECISION,
            scale = MoneyConstants.DATABASE_SCALE
    )
    private BigDecimal subtotalAmount;

    @Column(
            name = "total_amount",
            nullable = false,
            precision = MoneyConstants.DATABASE_PRECISION,
            scale = MoneyConstants.DATABASE_SCALE
    )
    private BigDecimal totalAmount;

    @Column(name = "expected_delivery_date")
    private LocalDate expectedDeliveryDate;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private PurchaseOrderStatus status;

    @Column(name = "approval_required_snapshot", nullable = false)
    private boolean approvalRequiredSnapshot;

    @Column(name = "created_by_user_id")
    private UUID createdByUserId;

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

    @Column(name = "notes", columnDefinition = "TEXT")
    private String notes;

    protected PurchaseOrderEntity() {
    }

    public PurchaseOrderEntity(
            UUID companyId,
            String poNumber,
            UUID supplierId,
            UUID warehouseId,
            UUID purchaseRequestId,
            String supplierCodeSnapshot,
            String supplierNameSnapshot,
            String currency,
            BigDecimal subtotalAmount,
            LocalDate expectedDeliveryDate,
            UUID createdByUserId,
            String notes
    ) {
        assignCompanyId(companyId);
        this.poNumber = Objects.requireNonNull(poNumber, "poNumber is required").trim();
        this.supplierId = Objects.requireNonNull(supplierId, "supplierId is required");
        this.warehouseId = Objects.requireNonNull(warehouseId, "warehouseId is required");
        this.purchaseRequestId = purchaseRequestId;
        this.supplierCodeSnapshot = supplierCodeSnapshot;
        this.supplierNameSnapshot = Objects.requireNonNull(supplierNameSnapshot, "supplierNameSnapshot is required");
        this.currency = currency != null ? currency : MoneyConstants.DEFAULT_CURRENCY_CODE;
        BigDecimal normalized = MoneyConstants.normalizeStorageAmount(
                subtotalAmount != null ? subtotalAmount : BigDecimal.ZERO
        );
        this.subtotalAmount = normalized;
        this.totalAmount = normalized;
        this.expectedDeliveryDate = expectedDeliveryDate;
        this.status = PurchaseOrderStatus.DRAFT;
        this.approvalRequiredSnapshot = true;
        this.createdByUserId = createdByUserId;
        this.notes = notes;
    }

    public void updateDraft(LocalDate expectedDeliveryDate, String notes, BigDecimal newSubtotal) {
        if (this.status != PurchaseOrderStatus.DRAFT) {
            throw new BusinessRuleException(
                    "PURCHASE_ORDER_NOT_EDITABLE",
                    "Only DRAFT purchase orders can be modified"
            );
        }
        this.expectedDeliveryDate = expectedDeliveryDate;
        this.notes = notes;
        if (newSubtotal != null) {
            BigDecimal normalized = MoneyConstants.normalizeStorageAmount(newSubtotal);
            this.subtotalAmount = normalized;
            this.totalAmount = normalized;
        }
    }

    public void submit(boolean approvalRequired, Instant now) {
        if (this.status != PurchaseOrderStatus.DRAFT) {
            throw new BusinessRuleException(
                    "INVALID_PURCHASE_ORDER_TRANSITION",
                    "Only DRAFT purchase orders can be submitted"
            );
        }
        this.approvalRequiredSnapshot = approvalRequired;
        this.submittedAt = now;
        if (approvalRequired) {
            this.status = PurchaseOrderStatus.PENDING_APPROVAL;
        } else {
            this.status = PurchaseOrderStatus.APPROVED;
            this.approvedAt = now;
        }
    }

    public void approve(UUID actorUserId, boolean allowSelfApproval, Instant now) {
        if (this.status != PurchaseOrderStatus.PENDING_APPROVAL) {
            throw new BusinessRuleException(
                    "INVALID_PURCHASE_ORDER_TRANSITION",
                    "Only PENDING_APPROVAL purchase orders can be approved"
            );
        }
        if (!allowSelfApproval && this.createdByUserId != null && this.createdByUserId.equals(actorUserId)) {
            throw new BusinessRuleException(
                    "SELF_APPROVAL_NOT_ALLOWED",
                    "Purchase order creator cannot approve their own purchase order under company procurement policy"
            );
        }
        this.status = PurchaseOrderStatus.APPROVED;
        this.approvedByUserId = actorUserId;
        this.approvedAt = now;
    }

    public void reject(UUID actorUserId, String reason, Instant now) {
        if (this.status != PurchaseOrderStatus.PENDING_APPROVAL) {
            throw new BusinessRuleException(
                    "INVALID_PURCHASE_ORDER_TRANSITION",
                    "Only PENDING_APPROVAL purchase orders can be rejected"
            );
        }
        if (reason == null || reason.isBlank()) {
            throw new BusinessRuleException("REJECTION_REASON_REQUIRED", "Rejection reason is required");
        }
        this.status = PurchaseOrderStatus.REJECTED;
        this.rejectedByUserId = actorUserId;
        this.rejectedAt = now;
        this.rejectionReason = reason.trim();
    }

    public void cancel(UUID actorUserId, String reason, BigDecimal totalReceivedQuantity, Instant now) {
        if (this.status == PurchaseOrderStatus.PARTIALLY_RECEIVED
                || this.status == PurchaseOrderStatus.RECEIVED
                || (totalReceivedQuantity != null && totalReceivedQuantity.compareTo(BigDecimal.ZERO) > 0)) {
            throw new BusinessRuleException(
                    "CANNOT_CANCEL_RECEIVED_PO",
                    "Purchase order cannot be cancelled after goods have been received"
            );
        }
        if (this.status == PurchaseOrderStatus.CANCELLED) {
            throw new BusinessRuleException(
                    "INVALID_PURCHASE_ORDER_TRANSITION",
                    "Purchase order in status " + this.status + " cannot be cancelled"
            );
        }
        this.status = PurchaseOrderStatus.CANCELLED;
        this.cancelledByUserId = actorUserId;
        this.cancelledAt = now;
        this.cancellationReason = reason;
    }

    public void applyReceiptProgress(boolean anyStockReceivedTotal, boolean allItemsFullyReceived) {
        if (this.status != PurchaseOrderStatus.APPROVED && this.status != PurchaseOrderStatus.PARTIALLY_RECEIVED) {
            throw new BusinessRuleException(
                    "PURCHASE_ORDER_NOT_RECEIVABLE",
                    "Goods can only be received against APPROVED or PARTIALLY_RECEIVED purchase orders"
            );
        }
        if (allItemsFullyReceived) {
            this.status = PurchaseOrderStatus.RECEIVED;
        } else if (anyStockReceivedTotal) {
            this.status = PurchaseOrderStatus.PARTIALLY_RECEIVED;
        }
    }

    public String getPoNumber() {
        return poNumber;
    }

    public UUID getSupplierId() {
        return supplierId;
    }

    public UUID getWarehouseId() {
        return warehouseId;
    }

    public UUID getPurchaseRequestId() {
        return purchaseRequestId;
    }

    public String getSupplierCodeSnapshot() {
        return supplierCodeSnapshot;
    }

    public String getSupplierNameSnapshot() {
        return supplierNameSnapshot;
    }

    public String getCurrency() {
        return currency;
    }

    public BigDecimal getSubtotalAmount() {
        return subtotalAmount;
    }

    public BigDecimal getTotalAmount() {
        return totalAmount;
    }

    public LocalDate getExpectedDeliveryDate() {
        return expectedDeliveryDate;
    }

    public PurchaseOrderStatus getStatus() {
        return status;
    }

    public boolean isApprovalRequiredSnapshot() {
        return approvalRequiredSnapshot;
    }

    public UUID getCreatedByUserId() {
        return createdByUserId;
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

    public String getNotes() {
        return notes;
    }
}

