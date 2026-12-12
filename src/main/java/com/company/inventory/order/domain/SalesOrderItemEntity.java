package com.company.inventory.order.domain;

import com.company.inventory.common.domain.MoneyConstants;
import com.company.inventory.common.domain.TenantScopedEntity;
import com.company.inventory.common.exception.BusinessRuleException;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "sales_order_items")
public class SalesOrderItemEntity extends TenantScopedEntity {

    private static final BigDecimal HUNDRED = new BigDecimal("100");

    @Column(name = "sales_order_id", nullable = false)
    private UUID salesOrderId;

    @Column(name = "product_variant_id", nullable = false)
    private UUID productVariantId;

    @Column(name = "warehouse_id", nullable = false)
    private UUID warehouseId;

    @Column(name = "sku_snapshot", nullable = false, length = 100)
    private String skuSnapshot;

    @Column(name = "product_name_snapshot", nullable = false, length = 255)
    private String productNameSnapshot;

    @Column(name = "variant_name_snapshot", nullable = false, length = 255)
    private String variantNameSnapshot;

    @Column(name = "ordered_quantity", nullable = false, precision = MoneyConstants.DATABASE_PRECISION, scale = MoneyConstants.DATABASE_SCALE)
    private BigDecimal orderedQuantity;

    @Column(name = "dispatched_quantity", nullable = false, precision = MoneyConstants.DATABASE_PRECISION, scale = MoneyConstants.DATABASE_SCALE)
    private BigDecimal dispatchedQuantity;

    @Column(name = "delivered_quantity", nullable = false, precision = MoneyConstants.DATABASE_PRECISION, scale = MoneyConstants.DATABASE_SCALE)
    private BigDecimal deliveredQuantity;

    @Column(name = "returned_quantity", nullable = false, precision = MoneyConstants.DATABASE_PRECISION, scale = MoneyConstants.DATABASE_SCALE)
    private BigDecimal returnedQuantity;

    @Column(name = "unit_price", nullable = false, precision = MoneyConstants.DATABASE_PRECISION, scale = MoneyConstants.DATABASE_SCALE)
    private BigDecimal unitPrice;

    @Enumerated(EnumType.STRING)
    @Column(name = "discount_type", nullable = false, length = 20)
    private DiscountType discountType;

    @Column(name = "discount_value", nullable = false, precision = MoneyConstants.DATABASE_PRECISION, scale = MoneyConstants.DATABASE_SCALE)
    private BigDecimal discountValue;

    @Column(name = "discount_amount", nullable = false, precision = MoneyConstants.DATABASE_PRECISION, scale = MoneyConstants.DATABASE_SCALE)
    private BigDecimal discountAmount;

    @Column(name = "line_subtotal", nullable = false, precision = MoneyConstants.DATABASE_PRECISION, scale = MoneyConstants.DATABASE_SCALE)
    private BigDecimal lineSubtotal;

    @Column(name = "line_net_amount", nullable = false, precision = MoneyConstants.DATABASE_PRECISION, scale = MoneyConstants.DATABASE_SCALE)
    private BigDecimal lineNetAmount;

    @Column(name = "notes", columnDefinition = "TEXT")
    private String notes;

    protected SalesOrderItemEntity() {
    }

    public SalesOrderItemEntity(
            UUID companyId,
            UUID salesOrderId,
            UUID productVariantId,
            UUID warehouseId,
            String skuSnapshot,
            String productNameSnapshot,
            String variantNameSnapshot,
            BigDecimal orderedQuantity,
            BigDecimal unitPrice,
            DiscountType discountType,
            BigDecimal discountValue,
            String notes
    ) {
        assignCompanyId(companyId);
        this.salesOrderId = Objects.requireNonNull(salesOrderId, "salesOrderId is required");
        this.productVariantId = Objects.requireNonNull(productVariantId, "productVariantId is required");
        this.warehouseId = Objects.requireNonNull(warehouseId, "warehouseId is required");
        this.skuSnapshot = Objects.requireNonNull(skuSnapshot, "skuSnapshot is required");
        this.productNameSnapshot = Objects.requireNonNull(productNameSnapshot, "productNameSnapshot is required");
        this.variantNameSnapshot = Objects.requireNonNull(variantNameSnapshot, "variantNameSnapshot is required");

        BigDecimal qty = MoneyConstants.normalizeStorageAmount(orderedQuantity);
        if (qty == null || qty.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessRuleException("INVALID_QUANTITY", "orderedQuantity must be greater than zero");
        }
        BigDecimal price = MoneyConstants.normalizeStorageAmount(unitPrice);
        if (price == null || price.compareTo(BigDecimal.ZERO) < 0) {
            throw new BusinessRuleException("INVALID_UNIT_PRICE", "unitPrice must be zero or greater");
        }
        this.orderedQuantity = qty;
        this.dispatchedQuantity = MoneyConstants.normalizeStorageAmount(BigDecimal.ZERO);
        this.deliveredQuantity = MoneyConstants.normalizeStorageAmount(BigDecimal.ZERO);
        this.returnedQuantity = MoneyConstants.normalizeStorageAmount(BigDecimal.ZERO);
        this.unitPrice = price;
        this.lineSubtotal = MoneyConstants.normalizeStorageAmount(qty.multiply(price));
        this.discountType = discountType != null ? discountType : DiscountType.NONE;
        BigDecimal discVal = MoneyConstants.normalizeStorageAmount(discountValue != null ? discountValue : BigDecimal.ZERO);
        if (discVal.compareTo(BigDecimal.ZERO) < 0) {
            throw new BusinessRuleException("INVALID_DISCOUNT", "Item discount value must not be negative");
        }
        this.discountValue = discVal;

        this.discountAmount = switch (this.discountType) {
            case NONE -> MoneyConstants.normalizeStorageAmount(BigDecimal.ZERO);
            case PERCENTAGE -> {
                if (discVal.compareTo(HUNDRED) > 0) {
                    throw new BusinessRuleException("INVALID_DISCOUNT", "Item percentage discount cannot exceed 100%");
                }
                yield discVal.multiply(this.lineSubtotal)
                        .divide(HUNDRED, MoneyConstants.DATABASE_SCALE, RoundingMode.HALF_UP);
            }
            case FIXED -> {
                if (discVal.compareTo(this.lineSubtotal) > 0) {
                    throw new BusinessRuleException(
                            "INVALID_DISCOUNT",
                            "Fixed item discount cannot exceed line subtotal"
                    );
                }
                yield discVal;
            }
        };
        this.lineNetAmount = MoneyConstants.normalizeStorageAmount(this.lineSubtotal.subtract(this.discountAmount));
        this.notes = notes;
    }

    public UUID getSalesOrderId() {
        return salesOrderId;
    }

    public UUID getProductVariantId() {
        return productVariantId;
    }

    public UUID getWarehouseId() {
        return warehouseId;
    }

    public String getSkuSnapshot() {
        return skuSnapshot;
    }

    public String getProductNameSnapshot() {
        return productNameSnapshot;
    }

    public String getVariantNameSnapshot() {
        return variantNameSnapshot;
    }

    public BigDecimal getOrderedQuantity() {
        return orderedQuantity;
    }

    public BigDecimal getDispatchedQuantity() {
        return dispatchedQuantity;
    }

    public BigDecimal getDeliveredQuantity() {
        return deliveredQuantity;
    }

    public BigDecimal getReturnedQuantity() {
        return returnedQuantity;
    }

    public BigDecimal remainingReturnableQuantity() {
        return MoneyConstants.normalizeStorageAmount(dispatchedQuantity.subtract(returnedQuantity).max(BigDecimal.ZERO));
    }

    public void applyReturned(BigDecimal rawQty) {
        BigDecimal qty = MoneyConstants.normalizeStorageAmount(rawQty);
        if (qty == null || qty.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessRuleException("INVALID_QUANTITY", "Returned quantity must be greater than zero");
        }
        BigDecimal rem = remainingReturnableQuantity();
        if (qty.compareTo(rem) > 0) {
            throw new BusinessRuleException(
                    "RETURN_QUANTITY_EXCEEDS_DISPATCHED",
                    "Returned quantity (" + qty + ") exceeds remaining returnable dispatched quantity (" + rem
                            + ") for SKU " + skuSnapshot
            );
        }
        this.returnedQuantity = MoneyConstants.normalizeStorageAmount(this.returnedQuantity.add(qty));
    }

    public BigDecimal remainingDispatchQuantity() {
        return MoneyConstants.normalizeStorageAmount(orderedQuantity.subtract(dispatchedQuantity).max(BigDecimal.ZERO));
    }

    public BigDecimal remainingDeliveryQuantity() {
        return MoneyConstants.normalizeStorageAmount(dispatchedQuantity.subtract(deliveredQuantity).max(BigDecimal.ZERO));
    }

    public void applyDelivered(BigDecimal rawQty) {
        BigDecimal qty = MoneyConstants.normalizeStorageAmount(rawQty);
        if (qty == null || qty.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessRuleException("INVALID_QUANTITY", "Delivered quantity must be greater than zero");
        }
        BigDecimal rem = remainingDeliveryQuantity();
        if (qty.compareTo(rem) > 0) {
            throw new BusinessRuleException(
                    "DELIVERY_QUANTITY_EXCEEDS_DISPATCHED",
                    "Delivered quantity (" + qty + ") exceeds remaining undelivered dispatched quantity (" + rem
                            + ") for SKU " + skuSnapshot
            );
        }
        this.deliveredQuantity = MoneyConstants.normalizeStorageAmount(this.deliveredQuantity.add(qty));
    }

    public void applyDispatched(BigDecimal rawQty) {
        BigDecimal qty = MoneyConstants.normalizeStorageAmount(rawQty);
        if (qty == null || qty.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessRuleException("INVALID_QUANTITY", "Dispatched quantity must be greater than zero");
        }
        BigDecimal rem = remainingDispatchQuantity();
        if (qty.compareTo(rem) > 0) {
            throw new BusinessRuleException(
                    "DISPATCH_QUANTITY_EXCEEDS_ORDERED",
                    "Dispatch quantity (" + qty + ") exceeds remaining undispatched quantity (" + rem
                            + ") for SKU " + skuSnapshot
            );
        }
        this.dispatchedQuantity = MoneyConstants.normalizeStorageAmount(this.dispatchedQuantity.add(qty));
    }

    public BigDecimal getUnitPrice() {
        return unitPrice;
    }

    public DiscountType getDiscountType() {
        return discountType;
    }

    public BigDecimal getDiscountValue() {
        return discountValue;
    }

    public BigDecimal getDiscountAmount() {
        return discountAmount;
    }

    public BigDecimal getLineSubtotal() {
        return lineSubtotal;
    }

    public BigDecimal getLineNetAmount() {
        return lineNetAmount;
    }

    public String getNotes() {
        return notes;
    }
}

