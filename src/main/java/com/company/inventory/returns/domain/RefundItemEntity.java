package com.company.inventory.returns.domain;

import com.company.inventory.common.domain.AppendOnlyEntity;
import com.company.inventory.common.domain.MoneyConstants;
import com.company.inventory.common.exception.BusinessRuleException;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "refund_items")
public class RefundItemEntity extends AppendOnlyEntity {

    @Column(name = "company_id", nullable = false, updatable = false)
    private UUID companyId;

    @Column(name = "refund_id", nullable = false, updatable = false)
    private UUID refundId;

    @Column(name = "return_item_id", nullable = false, updatable = false)
    private UUID returnItemId;

    @Column(name = "quantity", nullable = false, precision = MoneyConstants.DATABASE_PRECISION, scale = MoneyConstants.DATABASE_SCALE)
    private BigDecimal quantity;

    @Column(name = "product_amount", nullable = false, precision = MoneyConstants.DATABASE_PRECISION, scale = MoneyConstants.DATABASE_SCALE)
    private BigDecimal productAmount;

    @Column(name = "discount_adjustment", nullable = false, precision = MoneyConstants.DATABASE_PRECISION, scale = MoneyConstants.DATABASE_SCALE)
    private BigDecimal discountAdjustment;

    @Column(name = "tax_adjustment", nullable = false, precision = MoneyConstants.DATABASE_PRECISION, scale = MoneyConstants.DATABASE_SCALE)
    private BigDecimal taxAdjustment;

    @Column(name = "shipping_adjustment", nullable = false, precision = MoneyConstants.DATABASE_PRECISION, scale = MoneyConstants.DATABASE_SCALE)
    private BigDecimal shippingAdjustment;

    @Column(name = "refund_amount", nullable = false, precision = MoneyConstants.DATABASE_PRECISION, scale = MoneyConstants.DATABASE_SCALE)
    private BigDecimal refundAmount;

    @Column(name = "currency", nullable = false, length = 3, updatable = false)
    private String currency;

    protected RefundItemEntity() {
    }

    public RefundItemEntity(
            UUID companyId,
            UUID refundId,
            UUID returnItemId,
            BigDecimal quantity,
            BigDecimal productAmount,
            BigDecimal discountAdjustment,
            BigDecimal taxAdjustment,
            BigDecimal shippingAdjustment,
            BigDecimal refundAmount,
            String currency
    ) {
        this.companyId = Objects.requireNonNull(companyId, "companyId is required");
        this.refundId = Objects.requireNonNull(refundId, "refundId is required");
        this.returnItemId = Objects.requireNonNull(returnItemId, "returnItemId is required");
        this.quantity = requirePositive(quantity, "quantity");
        this.productAmount = nonNegative(productAmount, "productAmount");
        this.discountAdjustment = nonNegative(discountAdjustment, "discountAdjustment");
        this.taxAdjustment = nonNegative(taxAdjustment, "taxAdjustment");
        this.shippingAdjustment = nonNegative(shippingAdjustment, "shippingAdjustment");
        this.refundAmount = nonNegative(refundAmount, "refundAmount");
        this.currency = currency != null ? currency : "ETB";
    }

    public static BigDecimal computeRefundAmount(
            BigDecimal productAmount,
            BigDecimal discountAdjustment,
            BigDecimal taxAdjustment,
            BigDecimal shippingAdjustment
    ) {
        BigDecimal product = nonNegative(productAmount, "productAmount");
        BigDecimal discount = nonNegative(discountAdjustment, "discountAdjustment");
        BigDecimal tax = nonNegative(taxAdjustment, "taxAdjustment");
        BigDecimal shipping = nonNegative(shippingAdjustment, "shippingAdjustment");
        BigDecimal amount = product.subtract(discount).add(tax).add(shipping);
        if (amount.compareTo(BigDecimal.ZERO) < 0) {
            throw new BusinessRuleException(
                    "INVALID_REFUND_AMOUNT",
                    "Refund line amount cannot be negative after adjustments"
            );
        }
        return MoneyConstants.normalizeStorageAmount(amount);
    }

    private static BigDecimal requirePositive(BigDecimal raw, String fieldName) {
        BigDecimal value = MoneyConstants.normalizeStorageAmount(raw);
        if (value == null || value.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessRuleException("INVALID_QUANTITY", fieldName + " must be greater than zero");
        }
        return value;
    }

    private static BigDecimal nonNegative(BigDecimal raw, String fieldName) {
        BigDecimal value = MoneyConstants.normalizeStorageAmount(raw != null ? raw : BigDecimal.ZERO);
        if (value.compareTo(BigDecimal.ZERO) < 0) {
            throw new BusinessRuleException("INVALID_AMOUNT", fieldName + " must not be negative");
        }
        return value;
    }

    public UUID getCompanyId() {
        return companyId;
    }

    public UUID getRefundId() {
        return refundId;
    }

    public UUID getReturnItemId() {
        return returnItemId;
    }

    public BigDecimal getQuantity() {
        return quantity;
    }

    public BigDecimal getProductAmount() {
        return productAmount;
    }

    public BigDecimal getDiscountAdjustment() {
        return discountAdjustment;
    }

    public BigDecimal getTaxAdjustment() {
        return taxAdjustment;
    }

    public BigDecimal getShippingAdjustment() {
        return shippingAdjustment;
    }

    public BigDecimal getRefundAmount() {
        return refundAmount;
    }

    public String getCurrency() {
        return currency;
    }
}
