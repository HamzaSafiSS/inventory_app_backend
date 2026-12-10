package com.company.inventory.payment.domain;

import com.company.inventory.common.domain.AppendOnlyEntity;
import com.company.inventory.common.domain.MoneyConstants;
import com.company.inventory.common.exception.BusinessRuleException;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "payment_allocations")
public class PaymentAllocationEntity extends AppendOnlyEntity {

    @Column(name = "company_id", nullable = false, updatable = false)
    private UUID companyId;

    @Column(name = "payment_id", nullable = false, updatable = false)
    private UUID paymentId;

    @Column(name = "sales_order_id", nullable = false, updatable = false)
    private UUID salesOrderId;

    @Column(name = "allocated_amount", nullable = false, updatable = false, precision = MoneyConstants.DATABASE_PRECISION, scale = MoneyConstants.DATABASE_SCALE)
    private BigDecimal allocatedAmount;

    @Column(name = "currency", nullable = false, updatable = false, length = 3)
    private String currency;

    @Column(name = "allocated_by_user_id", updatable = false)
    private UUID allocatedByUserId;

    @Column(name = "allocated_at", nullable = false, updatable = false)
    private Instant allocatedAt;

    @Column(name = "notes", updatable = false, columnDefinition = "TEXT")
    private String notes;

    protected PaymentAllocationEntity() {
    }

    public PaymentAllocationEntity(
            UUID companyId,
            UUID paymentId,
            UUID salesOrderId,
            BigDecimal allocatedAmount,
            String currency,
            UUID allocatedByUserId,
            Instant allocatedAt,
            String notes
    ) {
        this.companyId = Objects.requireNonNull(companyId, "companyId is required");
        this.paymentId = Objects.requireNonNull(paymentId, "paymentId is required");
        this.salesOrderId = Objects.requireNonNull(salesOrderId, "salesOrderId is required");
        BigDecimal norm = MoneyConstants.normalizeStorageAmount(allocatedAmount);
        if (norm == null || norm.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessRuleException("INVALID_ALLOCATION_AMOUNT", "Allocation amount must be greater than zero");
        }
        this.allocatedAmount = norm;
        this.currency = currency != null ? currency : MoneyConstants.DEFAULT_CURRENCY_CODE;
        this.allocatedByUserId = allocatedByUserId;
        this.allocatedAt = allocatedAt != null ? allocatedAt : Instant.now();
        this.notes = notes;
    }

    public UUID getCompanyId() {
        return companyId;
    }

    public UUID getPaymentId() {
        return paymentId;
    }

    public UUID getSalesOrderId() {
        return salesOrderId;
    }

    public BigDecimal getAllocatedAmount() {
        return allocatedAmount;
    }

    public String getCurrency() {
        return currency;
    }

    public UUID getAllocatedByUserId() {
        return allocatedByUserId;
    }

    public Instant getAllocatedAt() {
        return allocatedAt;
    }

    public String getNotes() {
        return notes;
    }
}

