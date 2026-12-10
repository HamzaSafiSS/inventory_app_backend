package com.company.inventory.payment.domain;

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
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "payments")
public class PaymentEntity extends TenantScopedEntity {

    @Column(name = "payment_number", nullable = false, length = 80)
    private String paymentNumber;

    @Column(name = "customer_id")
    private UUID customerId;

    @Enumerated(EnumType.STRING)
    @Column(name = "payment_method", nullable = false, length = 30)
    private PaymentMethod paymentMethod;

    @Column(name = "payment_reference", length = 120)
    private String paymentReference;

    @Column(name = "currency", nullable = false, length = 3)
    private String currency;

    @Column(name = "amount", nullable = false, precision = MoneyConstants.DATABASE_PRECISION, scale = MoneyConstants.DATABASE_SCALE)
    private BigDecimal amount;

    @Column(name = "allocated_amount", nullable = false, precision = MoneyConstants.DATABASE_PRECISION, scale = MoneyConstants.DATABASE_SCALE)
    private BigDecimal allocatedAmount;

    @Column(name = "unallocated_amount", nullable = false, precision = MoneyConstants.DATABASE_PRECISION, scale = MoneyConstants.DATABASE_SCALE)
    private BigDecimal unallocatedAmount;

    @Column(name = "received_at", nullable = false)
    private Instant receivedAt;

    @Column(name = "recorded_by_user_id")
    private UUID recordedByUserId;

    @Column(name = "notes", columnDefinition = "TEXT")
    private String notes;

    protected PaymentEntity() {
    }

    public PaymentEntity(
            UUID companyId,
            String paymentNumber,
            UUID customerId,
            PaymentMethod paymentMethod,
            String paymentReference,
            String currency,
            BigDecimal amount,
            Instant receivedAt,
            UUID recordedByUserId,
            String notes
    ) {
        assignCompanyId(companyId);
        this.paymentNumber = Objects.requireNonNull(paymentNumber, "paymentNumber is required").trim();
        this.customerId = customerId;
        this.paymentMethod = Objects.requireNonNull(paymentMethod, "paymentMethod is required");
        this.paymentReference = paymentReference;
        this.currency = currency != null ? currency : MoneyConstants.DEFAULT_CURRENCY_CODE;
        BigDecimal normAmount = MoneyConstants.normalizeStorageAmount(amount);
        if (normAmount == null || normAmount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessRuleException("INVALID_PAYMENT_AMOUNT", "Payment amount must be greater than zero");
        }
        this.amount = normAmount;
        this.allocatedAmount = MoneyConstants.normalizeStorageAmount(BigDecimal.ZERO);
        this.unallocatedAmount = normAmount;
        this.receivedAt = receivedAt != null ? receivedAt : Instant.now();
        this.recordedByUserId = recordedByUserId;
        this.notes = notes;
    }

    public void allocate(BigDecimal rawAmount) {
        BigDecimal alloc = MoneyConstants.normalizeStorageAmount(rawAmount);
        if (alloc == null || alloc.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessRuleException("INVALID_ALLOCATION_AMOUNT", "Allocation amount must be greater than zero");
        }
        if (alloc.compareTo(this.unallocatedAmount) > 0) {
            throw new BusinessRuleException(
                    "INSUFFICIENT_UNALLOCATED_PAYMENT",
                    "Allocation amount (" + alloc + ") exceeds unallocated payment balance (" + this.unallocatedAmount + ")"
            );
        }
        this.allocatedAmount = MoneyConstants.normalizeStorageAmount(this.allocatedAmount.add(alloc));
        this.unallocatedAmount = MoneyConstants.normalizeStorageAmount(this.amount.subtract(this.allocatedAmount));
    }

    public String getPaymentNumber() {
        return paymentNumber;
    }

    public UUID getCustomerId() {
        return customerId;
    }

    public PaymentMethod getPaymentMethod() {
        return paymentMethod;
    }

    public String getPaymentReference() {
        return paymentReference;
    }

    public String getCurrency() {
        return currency;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public BigDecimal getAllocatedAmount() {
        return allocatedAmount;
    }

    public BigDecimal getUnallocatedAmount() {
        return unallocatedAmount;
    }

    public Instant getReceivedAt() {
        return receivedAt;
    }

    public UUID getRecordedByUserId() {
        return recordedByUserId;
    }

    public String getNotes() {
        return notes;
    }
}

