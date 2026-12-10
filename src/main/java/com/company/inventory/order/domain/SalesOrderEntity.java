package com.company.inventory.order.domain;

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
import java.math.RoundingMode;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "sales_orders")
public class SalesOrderEntity extends TenantScopedEntity {

    private static final BigDecimal HUNDRED = new BigDecimal("100");

    @Column(name = "order_number", nullable = false, length = 80)
    private String orderNumber;

    @Enumerated(EnumType.STRING)
    @Column(name = "order_source", nullable = false, length = 30)
    private OrderSource orderSource;

    @Column(name = "external_source_name", length = 80)
    private String externalSourceName;

    @Column(name = "external_order_reference", length = 120)
    private String externalOrderReference;

    @Column(name = "customer_id", nullable = false)
    private UUID customerId;

    @Column(name = "customer_account_id")
    private UUID customerAccountId;

    @Column(name = "customer_name_snapshot", nullable = false, length = 200)
    private String customerNameSnapshot;

    @Column(name = "delivery_address_id")
    private UUID deliveryAddressId;

    @Column(name = "delivery_address_snapshot", columnDefinition = "TEXT")
    private String deliveryAddressSnapshot;

    @Column(name = "primary_warehouse_id")
    private UUID primaryWarehouseId;

    @Column(name = "currency", nullable = false, length = 3)
    private String currency;

    @Column(name = "subtotal_amount", nullable = false, precision = MoneyConstants.DATABASE_PRECISION, scale = MoneyConstants.DATABASE_SCALE)
    private BigDecimal subtotalAmount;

    @Column(name = "item_discount_total", nullable = false, precision = MoneyConstants.DATABASE_PRECISION, scale = MoneyConstants.DATABASE_SCALE)
    private BigDecimal itemDiscountTotal;

    @Enumerated(EnumType.STRING)
    @Column(name = "order_discount_type", nullable = false, length = 20)
    private DiscountType orderDiscountType;

    @Column(name = "order_discount_value", nullable = false, precision = MoneyConstants.DATABASE_PRECISION, scale = MoneyConstants.DATABASE_SCALE)
    private BigDecimal orderDiscountValue;

    @Column(name = "order_discount_amount", nullable = false, precision = MoneyConstants.DATABASE_PRECISION, scale = MoneyConstants.DATABASE_SCALE)
    private BigDecimal orderDiscountAmount;

    @Column(name = "shipping_charge", nullable = false, precision = MoneyConstants.DATABASE_PRECISION, scale = MoneyConstants.DATABASE_SCALE)
    private BigDecimal shippingCharge;

    @Column(name = "tax_exempt", nullable = false)
    private boolean taxExempt;

    @Column(name = "tax_label_snapshot", length = 60)
    private String taxLabelSnapshot;

    @Column(name = "tax_rate_percent_snapshot", nullable = false, precision = 7, scale = 4)
    private BigDecimal taxRatePercentSnapshot;

    @Column(name = "taxable_amount", nullable = false, precision = MoneyConstants.DATABASE_PRECISION, scale = MoneyConstants.DATABASE_SCALE)
    private BigDecimal taxableAmount;

    @Column(name = "tax_amount", nullable = false, precision = MoneyConstants.DATABASE_PRECISION, scale = MoneyConstants.DATABASE_SCALE)
    private BigDecimal taxAmount;

    @Column(name = "total_payable_amount", nullable = false, precision = MoneyConstants.DATABASE_PRECISION, scale = MoneyConstants.DATABASE_SCALE)
    private BigDecimal totalPayableAmount;

    @Column(name = "paid_amount", nullable = false, precision = MoneyConstants.DATABASE_PRECISION, scale = MoneyConstants.DATABASE_SCALE)
    private BigDecimal paidAmount;

    @Column(name = "outstanding_balance", nullable = false, precision = MoneyConstants.DATABASE_PRECISION, scale = MoneyConstants.DATABASE_SCALE)
    private BigDecimal outstandingBalance;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private OrderStatus status;

    @Column(name = "reservation_id")
    private UUID reservationId;

    @Column(name = "reservation_policy_snapshot", length = 60)
    private String reservationPolicySnapshot;

    @Column(name = "reservation_expires_at")
    private Instant reservationExpiresAt;

    @Column(name = "created_by_user_id")
    private UUID createdByUserId;

    @Column(name = "submitted_at")
    private Instant submittedAt;

    @Column(name = "confirmed_by_user_id")
    private UUID confirmedByUserId;

    @Column(name = "confirmed_at")
    private Instant confirmedAt;

    @Column(name = "cancelled_by_user_id")
    private UUID cancelledByUserId;

    @Column(name = "cancelled_at")
    private Instant cancelledAt;

    @Column(name = "cancellation_reason", columnDefinition = "TEXT")
    private String cancellationReason;

    @Column(name = "notes", columnDefinition = "TEXT")
    private String notes;

    protected SalesOrderEntity() {
    }

    public SalesOrderEntity(
            UUID companyId,
            String orderNumber,
            OrderSource orderSource,
            String externalSourceName,
            String externalOrderReference,
            UUID customerId,
            UUID customerAccountId,
            String customerNameSnapshot,
            UUID deliveryAddressId,
            String deliveryAddressSnapshot,
            UUID primaryWarehouseId,
            String currency,
            DiscountType orderDiscountType,
            BigDecimal orderDiscountValue,
            BigDecimal shippingCharge,
            boolean taxExempt,
            String taxLabelSnapshot,
            BigDecimal taxRatePercentSnapshot,
            UUID createdByUserId,
            String notes
    ) {
        assignCompanyId(companyId);
        this.orderNumber = Objects.requireNonNull(orderNumber, "orderNumber is required").trim();
        this.orderSource = Objects.requireNonNull(orderSource, "orderSource is required");
        this.externalSourceName = externalSourceName;
        this.externalOrderReference = externalOrderReference;
        this.customerId = Objects.requireNonNull(customerId, "customerId is required");
        this.customerAccountId = customerAccountId;
        this.customerNameSnapshot = Objects.requireNonNull(customerNameSnapshot, "customerNameSnapshot is required");
        this.deliveryAddressId = deliveryAddressId;
        this.deliveryAddressSnapshot = deliveryAddressSnapshot;
        this.primaryWarehouseId = primaryWarehouseId;
        this.currency = currency != null ? currency : MoneyConstants.DEFAULT_CURRENCY_CODE;
        this.orderDiscountType = orderDiscountType != null ? orderDiscountType : DiscountType.NONE;
        this.orderDiscountValue = normNonNegative(orderDiscountValue, "orderDiscountValue");
        this.shippingCharge = normNonNegative(shippingCharge, "shippingCharge");
        this.taxExempt = taxExempt;
        this.taxLabelSnapshot = taxLabelSnapshot;
        this.taxRatePercentSnapshot = normNonNegative(taxRatePercentSnapshot, "taxRatePercent");

        BigDecimal zero = MoneyConstants.normalizeStorageAmount(BigDecimal.ZERO);
        this.subtotalAmount = zero;
        this.itemDiscountTotal = zero;
        this.orderDiscountAmount = zero;
        this.taxableAmount = zero;
        this.taxAmount = zero;
        this.totalPayableAmount = zero;
        this.paidAmount = zero;
        this.outstandingBalance = zero;
        this.status = OrderStatus.DRAFT;
        this.createdByUserId = createdByUserId;
        this.notes = notes;
    }

    /**
     * Applies the approved calculation sequence:
     * 1. Subtotal -> 2. Item discount -> 3. Order discount -> 4. Shipping -> 5. Tax -> 6. Final payable.
     */
    public void recalculateTotals(
            BigDecimal rawSubtotal,
            BigDecimal rawItemDiscountTotal,
            boolean shippingTaxable
    ) {
        this.subtotalAmount = normNonNegative(rawSubtotal, "subtotalAmount");
        this.itemDiscountTotal = normNonNegative(rawItemDiscountTotal, "itemDiscountTotal");
        BigDecimal afterItemDiscounts = MoneyConstants.normalizeStorageAmount(
                this.subtotalAmount.subtract(this.itemDiscountTotal).max(BigDecimal.ZERO)
        );

        this.orderDiscountAmount = switch (this.orderDiscountType) {
            case NONE -> MoneyConstants.normalizeStorageAmount(BigDecimal.ZERO);
            case PERCENTAGE -> {
                if (this.orderDiscountValue.compareTo(HUNDRED) > 0) {
                    throw new BusinessRuleException(
                            "INVALID_DISCOUNT",
                            "Percentage order discount cannot exceed 100%"
                    );
                }
                yield this.orderDiscountValue.multiply(afterItemDiscounts)
                        .divide(HUNDRED, MoneyConstants.DATABASE_SCALE, RoundingMode.HALF_UP);
            }
            case FIXED -> {
                if (this.orderDiscountValue.compareTo(afterItemDiscounts) > 0) {
                    throw new BusinessRuleException(
                            "INVALID_DISCOUNT",
                            "Fixed order discount (" + this.orderDiscountValue
                                    + ") cannot exceed net order amount (" + afterItemDiscounts + ")"
                    );
                }
                yield this.orderDiscountValue;
            }
        };

        BigDecimal netAfterOrderDiscount = MoneyConstants.normalizeStorageAmount(
                afterItemDiscounts.subtract(this.orderDiscountAmount)
        );

        if (this.taxExempt || this.taxRatePercentSnapshot.compareTo(BigDecimal.ZERO) == 0) {
            this.taxableAmount = MoneyConstants.normalizeStorageAmount(BigDecimal.ZERO);
            this.taxAmount = MoneyConstants.normalizeStorageAmount(BigDecimal.ZERO);
        } else {
            BigDecimal base = shippingTaxable
                    ? netAfterOrderDiscount.add(this.shippingCharge)
                    : netAfterOrderDiscount;
            this.taxableAmount = MoneyConstants.normalizeStorageAmount(base);
            this.taxAmount = this.taxableAmount.multiply(this.taxRatePercentSnapshot)
                    .divide(HUNDRED, MoneyConstants.DATABASE_SCALE, RoundingMode.HALF_UP);
        }

        this.totalPayableAmount = MoneyConstants.normalizeStorageAmount(
                netAfterOrderDiscount.add(this.shippingCharge).add(this.taxAmount)
        );
        this.outstandingBalance = MoneyConstants.normalizeStorageAmount(
                this.totalPayableAmount.subtract(this.paidAmount)
        );
    }

    public void submit(Instant now) {
        if (this.status != OrderStatus.DRAFT) {
            throw new BusinessRuleException(
                    "INVALID_ORDER_TRANSITION",
                    "Only DRAFT orders can be submitted"
            );
        }
        this.status = OrderStatus.PENDING_CONFIRMATION;
        this.submittedAt = now;
    }

    public void confirm(
            UUID reservationId,
            String reservationPolicySnapshot,
            Instant reservationExpiresAt,
            UUID actorUserId,
            Instant now
    ) {
        if (this.status == OrderStatus.CONFIRMED) {
            throw new ConflictException(
                    "ORDER_ALREADY_CONFIRMED",
                    "Order " + orderNumber + " is already confirmed"
            );
        }
        if (this.status != OrderStatus.DRAFT && this.status != OrderStatus.PENDING_CONFIRMATION) {
            throw new BusinessRuleException(
                    "INVALID_ORDER_TRANSITION",
                    "Order in status " + this.status + " cannot be confirmed"
            );
        }
        if (this.submittedAt == null) {
            this.submittedAt = now;
        }
        this.status = OrderStatus.CONFIRMED;
        this.reservationId = Objects.requireNonNull(reservationId, "reservationId is required");
        this.reservationPolicySnapshot = reservationPolicySnapshot;
        this.reservationExpiresAt = reservationExpiresAt;
        this.confirmedByUserId = actorUserId;
        this.confirmedAt = now;
    }

    public void cancel(UUID actorUserId, String reason, Instant now) {
        if (this.status == OrderStatus.DISPATCHED || this.status == OrderStatus.PARTIALLY_DISPATCHED) {
            throw new BusinessRuleException(
                    "CANNOT_CANCEL_DISPATCHED_ORDER",
                    "Dispatched orders cannot be cancelled through ordinary cancellation"
            );
        }
        if (this.status == OrderStatus.DELIVERED) {
            throw new BusinessRuleException(
                    "CANNOT_CANCEL_DISPATCHED_ORDER",
                    "Delivered orders cannot be cancelled through ordinary cancellation"
            );
        }
        if (this.status == OrderStatus.CANCELLED) {
            return;
        }
        this.status = OrderStatus.CANCELLED;
        this.cancelledByUserId = actorUserId;
        this.cancelledAt = now;
        this.cancellationReason = reason;
    }

    public void markProcessing() {
        if (this.status == OrderStatus.CONFIRMED) {
            this.status = OrderStatus.PROCESSING;
        } else if (this.status != OrderStatus.PROCESSING && this.status != OrderStatus.PARTIALLY_DISPATCHED) {
            throw new BusinessRuleException(
                    "ORDER_NOT_ELIGIBLE_FOR_FULFILLMENT",
                    "Only CONFIRMED, PROCESSING, or PARTIALLY_DISPATCHED orders can enter fulfillment"
            );
        }
    }

    public void markExpired() {
        if (this.status == OrderStatus.CONFIRMED) {
            this.status = OrderStatus.EXPIRED;
        }
    }

    public void applyDispatchProgress(boolean allItemsFullyDispatched) {
        if (this.status != OrderStatus.CONFIRMED
                && this.status != OrderStatus.PROCESSING
                && this.status != OrderStatus.PARTIALLY_DISPATCHED) {
            throw new BusinessRuleException(
                    "INVALID_ORDER_TRANSITION",
                    "Order in status " + this.status + " cannot be dispatched"
            );
        }
        this.status = allItemsFullyDispatched
                ? OrderStatus.DISPATCHED
                : OrderStatus.PARTIALLY_DISPATCHED;
    }

    public void markDispatched() {
        applyDispatchProgress(true);
    }

    public void applyDeliveryProgress(boolean allItemsFullyDelivered) {
        if (this.status != OrderStatus.PARTIALLY_DISPATCHED
                && this.status != OrderStatus.DISPATCHED
                && this.status != OrderStatus.DELIVERED) {
            throw new BusinessRuleException(
                    "INVALID_ORDER_TRANSITION",
                    "Order in status " + this.status + " cannot record delivery completion"
            );
        }
        if (allItemsFullyDelivered) {
            this.status = OrderStatus.DELIVERED;
        }
    }

    public void applyPaymentAllocation(BigDecimal rawAmount) {
        if (this.status == OrderStatus.CANCELLED || this.status == OrderStatus.EXPIRED) {
            throw new BusinessRuleException(
                    "CANNOT_ALLOCATE_TO_INACTIVE_ORDER",
                    "Cannot allocate payment to an order in status " + this.status
            );
        }
        BigDecimal amount = MoneyConstants.normalizeStorageAmount(rawAmount);
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessRuleException("INVALID_ALLOCATION_AMOUNT", "Allocation amount must be greater than zero");
        }
        if (amount.compareTo(this.outstandingBalance) > 0) {
            throw new BusinessRuleException(
                    "PAYMENT_EXCEEDS_OUTSTANDING_BALANCE",
                    "Allocation amount (" + amount + ") exceeds order outstanding balance (" + this.outstandingBalance + ")"
            );
        }
        this.paidAmount = MoneyConstants.normalizeStorageAmount(this.paidAmount.add(amount));
        this.outstandingBalance = MoneyConstants.normalizeStorageAmount(
                this.totalPayableAmount.subtract(this.paidAmount)
        );
    }

    private BigDecimal normNonNegative(BigDecimal raw, String fieldName) {
        BigDecimal val = MoneyConstants.normalizeStorageAmount(raw != null ? raw : BigDecimal.ZERO);
        if (val.compareTo(BigDecimal.ZERO) < 0) {
            throw new BusinessRuleException("INVALID_AMOUNT", fieldName + " must not be negative");
        }
        return val;
    }

    public String getOrderNumber() {
        return orderNumber;
    }

    public OrderSource getOrderSource() {
        return orderSource;
    }

    public String getExternalSourceName() {
        return externalSourceName;
    }

    public String getExternalOrderReference() {
        return externalOrderReference;
    }

    public UUID getCustomerId() {
        return customerId;
    }

    public UUID getCustomerAccountId() {
        return customerAccountId;
    }

    public String getCustomerNameSnapshot() {
        return customerNameSnapshot;
    }

    public UUID getDeliveryAddressId() {
        return deliveryAddressId;
    }

    public String getDeliveryAddressSnapshot() {
        return deliveryAddressSnapshot;
    }

    public UUID getPrimaryWarehouseId() {
        return primaryWarehouseId;
    }

    public String getCurrency() {
        return currency;
    }

    public BigDecimal getSubtotalAmount() {
        return subtotalAmount;
    }

    public BigDecimal getItemDiscountTotal() {
        return itemDiscountTotal;
    }

    public DiscountType getOrderDiscountType() {
        return orderDiscountType;
    }

    public BigDecimal getOrderDiscountValue() {
        return orderDiscountValue;
    }

    public BigDecimal getOrderDiscountAmount() {
        return orderDiscountAmount;
    }

    public BigDecimal getShippingCharge() {
        return shippingCharge;
    }

    public boolean isTaxExempt() {
        return taxExempt;
    }

    public String getTaxLabelSnapshot() {
        return taxLabelSnapshot;
    }

    public BigDecimal getTaxRatePercentSnapshot() {
        return taxRatePercentSnapshot;
    }

    public BigDecimal getTaxableAmount() {
        return taxableAmount;
    }

    public BigDecimal getTaxAmount() {
        return taxAmount;
    }

    public BigDecimal getTotalPayableAmount() {
        return totalPayableAmount;
    }

    public BigDecimal getPaidAmount() {
        return paidAmount;
    }

    public BigDecimal getOutstandingBalance() {
        return outstandingBalance;
    }

    public OrderStatus getStatus() {
        return status;
    }

    public UUID getReservationId() {
        return reservationId;
    }

    public String getReservationPolicySnapshot() {
        return reservationPolicySnapshot;
    }

    public Instant getReservationExpiresAt() {
        return reservationExpiresAt;
    }

    public UUID getCreatedByUserId() {
        return createdByUserId;
    }

    public Instant getSubmittedAt() {
        return submittedAt;
    }

    public UUID getConfirmedByUserId() {
        return confirmedByUserId;
    }

    public Instant getConfirmedAt() {
        return confirmedAt;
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

