package com.company.inventory.returns.domain;

import com.company.inventory.common.domain.MoneyConstants;
import com.company.inventory.common.domain.TenantScopedEntity;
import com.company.inventory.common.exception.BusinessRuleException;
import com.company.inventory.common.exception.ConflictException;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "refunds")
public class RefundEntity extends TenantScopedEntity {

    @Column(name = "return_request_id", nullable = false, updatable = false)
    private UUID returnRequestId;

    @Column(name = "sales_order_id", nullable = false, updatable = false)
    private UUID salesOrderId;

    @Column(name = "refund_reference", nullable = false, length = 80, updatable = false)
    private String refundReference;

    @Column(name = "currency", nullable = false, length = 3, updatable = false)
    private String currency;

    @Column(name = "refund_amount", nullable = false, precision = MoneyConstants.DATABASE_PRECISION, scale = MoneyConstants.DATABASE_SCALE)
    private BigDecimal refundAmount;

    @Enumerated(EnumType.STRING)
    @Column(name = "refund_status", nullable = false, length = 30)
    private RefundStatus refundStatus;

    @Column(name = "payment_reference", length = 120)
    private String paymentReference;

    @Column(name = "approved_by_user_id")
    private UUID approvedByUserId;

    @Column(name = "approved_at")
    private Instant approvedAt;

    @Column(name = "settled_at")
    private Instant settledAt;

    @Column(name = "recorded_by_user_id")
    private UUID recordedByUserId;

    @Column(name = "notes", columnDefinition = "TEXT")
    private String notes;

    protected RefundEntity() {
    }

    public RefundEntity(
            UUID companyId,
            UUID returnRequestId,
            UUID salesOrderId,
            String refundReference,
            String currency,
            BigDecimal refundAmount,
            String paymentReference,
            String notes
    ) {
        assignCompanyId(companyId);
        this.returnRequestId = Objects.requireNonNull(returnRequestId, "returnRequestId is required");
        this.salesOrderId = Objects.requireNonNull(salesOrderId, "salesOrderId is required");
        this.refundReference = Objects.requireNonNull(refundReference, "refundReference is required").trim();
        this.currency = currency != null ? currency : "ETB";
        BigDecimal amount = MoneyConstants.normalizeStorageAmount(refundAmount);
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessRuleException("INVALID_REFUND_AMOUNT", "Refund amount must be greater than zero");
        }
        this.refundAmount = amount;
        this.refundStatus = RefundStatus.PENDING;
        this.paymentReference = paymentReference;
        this.notes = notes;
    }

    public RefundStatus record(UUID userId, Instant now, String paymentReference, String notes) {
        if (this.refundStatus != RefundStatus.PENDING) {
            throw new ConflictException(
                    "REFUND_NOT_PENDING",
                    "Only a PENDING refund can be recorded; current status is " + this.refundStatus
            );
        }
        Instant effectiveNow = now != null ? now : Instant.now();
        this.refundStatus = RefundStatus.RECORDED;
        this.approvedByUserId = userId;
        this.approvedAt = effectiveNow;
        this.recordedByUserId = userId;
        this.settledAt = effectiveNow;
        if (paymentReference != null && !paymentReference.isBlank()) {
            this.paymentReference = paymentReference.trim();
        }
        if (notes != null && !notes.isBlank()) {
            this.notes = this.notes == null || this.notes.isBlank()
                    ? notes.trim()
                    : this.notes + "\n" + notes.trim();
        }
        return this.refundStatus;
    }

    public RefundStatus reject(String reason) {
        if (this.refundStatus == RefundStatus.RECORDED) {
            throw new ConflictException("REFUND_ALREADY_RECORDED", "A recorded refund cannot be rejected");
        }
        if (this.refundStatus == RefundStatus.REJECTED) {
            throw new ConflictException("REFUND_ALREADY_REJECTED", "Refund is already rejected");
        }
        this.refundStatus = RefundStatus.REJECTED;
        this.notes = reason;
        return this.refundStatus;
    }

    public UUID getReturnRequestId() {
        return returnRequestId;
    }

    public UUID getSalesOrderId() {
        return salesOrderId;
    }

    public String getRefundReference() {
        return refundReference;
    }

    public String getCurrency() {
        return currency;
    }

    public BigDecimal getRefundAmount() {
        return refundAmount;
    }

    public RefundStatus getRefundStatus() {
        return refundStatus;
    }

    public String getPaymentReference() {
        return paymentReference;
    }

    public UUID getApprovedByUserId() {
        return approvedByUserId;
    }

    public Instant getApprovedAt() {
        return approvedAt;
    }

    public Instant getSettledAt() {
        return settledAt;
    }

    public UUID getRecordedByUserId() {
        return recordedByUserId;
    }

    public String getNotes() {
        return notes;
    }
}
