package com.company.inventory.procurement.domain;

import com.company.inventory.common.domain.MoneyConstants;
import com.company.inventory.common.domain.TenantScopedEntity;
import com.company.inventory.common.exception.BusinessRuleException;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "purchase_order_items")
public class PurchaseOrderItemEntity extends TenantScopedEntity {

    @Column(name = "purchase_order_id", nullable = false)
    private UUID purchaseOrderId;

    @Column(name = "purchase_request_item_id")
    private UUID purchaseRequestItemId;

    @Column(name = "product_variant_id", nullable = false)
    private UUID productVariantId;

    @Column(name = "sku_snapshot", nullable = false, length = 100)
    private String skuSnapshot;

    @Column(name = "supplier_sku_snapshot", length = 100)
    private String supplierSkuSnapshot;

    @Column(name = "product_name_snapshot", nullable = false, length = 255)
    private String productNameSnapshot;

    @Column(name = "variant_name_snapshot", nullable = false, length = 255)
    private String variantNameSnapshot;

    @Column(
            name = "ordered_quantity",
            nullable = false,
            precision = MoneyConstants.DATABASE_PRECISION,
            scale = MoneyConstants.DATABASE_SCALE
    )
    private BigDecimal orderedQuantity;

    @Column(
            name = "received_quantity",
            nullable = false,
            precision = MoneyConstants.DATABASE_PRECISION,
            scale = MoneyConstants.DATABASE_SCALE
    )
    private BigDecimal receivedQuantity;

    @Column(
            name = "rejected_quantity",
            nullable = false,
            precision = MoneyConstants.DATABASE_PRECISION,
            scale = MoneyConstants.DATABASE_SCALE
    )
    private BigDecimal rejectedQuantity;

    @Column(
            name = "short_delivered_quantity",
            nullable = false,
            precision = MoneyConstants.DATABASE_PRECISION,
            scale = MoneyConstants.DATABASE_SCALE
    )
    private BigDecimal shortDeliveredQuantity;

    @Column(
            name = "unit_price",
            nullable = false,
            precision = MoneyConstants.DATABASE_PRECISION,
            scale = MoneyConstants.DATABASE_SCALE
    )
    private BigDecimal unitPrice;

    @Column(
            name = "line_total",
            nullable = false,
            precision = MoneyConstants.DATABASE_PRECISION,
            scale = MoneyConstants.DATABASE_SCALE
    )
    private BigDecimal lineTotal;

    @Column(name = "notes", columnDefinition = "TEXT")
    private String notes;

    protected PurchaseOrderItemEntity() {
    }

    public PurchaseOrderItemEntity(
            UUID companyId,
            UUID purchaseOrderId,
            UUID purchaseRequestItemId,
            UUID productVariantId,
            String skuSnapshot,
            String supplierSkuSnapshot,
            String productNameSnapshot,
            String variantNameSnapshot,
            BigDecimal orderedQuantity,
            BigDecimal unitPrice,
            String notes
    ) {
        assignCompanyId(companyId);
        this.purchaseOrderId = Objects.requireNonNull(purchaseOrderId, "purchaseOrderId is required");
        this.purchaseRequestItemId = purchaseRequestItemId;
        this.productVariantId = Objects.requireNonNull(productVariantId, "productVariantId is required");
        this.skuSnapshot = Objects.requireNonNull(skuSnapshot, "skuSnapshot is required");
        this.supplierSkuSnapshot = supplierSkuSnapshot;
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
        this.receivedQuantity = MoneyConstants.normalizeStorageAmount(BigDecimal.ZERO);
        this.rejectedQuantity = MoneyConstants.normalizeStorageAmount(BigDecimal.ZERO);
        this.shortDeliveredQuantity = MoneyConstants.normalizeStorageAmount(BigDecimal.ZERO);
        this.unitPrice = price;
        this.lineTotal = MoneyConstants.normalizeStorageAmount(qty.multiply(price));
        this.notes = notes;
    }

    public BigDecimal remainingOpenQuantity() {
        return MoneyConstants.normalizeStorageAmount(orderedQuantity.subtract(receivedQuantity).max(BigDecimal.ZERO));
    }

    public boolean isFullyReceived() {
        return remainingOpenQuantity().compareTo(BigDecimal.ZERO) == 0;
    }

    public void applyReceiptInspection(
            BigDecimal rawStockAddedQty,
            BigDecimal rawRejectedQty,
            BigDecimal rawShortDeliveredQty
    ) {
        BigDecimal stockAdded = nonNegative(rawStockAddedQty, "stockReceivedQuantity");
        BigDecimal rejected = nonNegative(rawRejectedQty, "rejectedQuantity");
        BigDecimal shortDelivered = nonNegative(rawShortDeliveredQty, "shortDeliveredQuantity");

        BigDecimal open = remainingOpenQuantity();
        BigDecimal physicalTotal = MoneyConstants.normalizeStorageAmount(stockAdded.add(rejected));
        if (stockAdded.compareTo(open) > 0 || physicalTotal.compareTo(open) > 0) {
            throw new BusinessRuleException(
                    "OVER_RECEIPT_NOT_ALLOWED",
                    "Receipt quantity (" + physicalTotal + ") exceeds remaining open quantity (" + open
                            + ") for variant " + skuSnapshot
            );
        }
        BigDecimal accountedTotal = MoneyConstants.normalizeStorageAmount(physicalTotal.add(shortDelivered));
        if (accountedTotal.compareTo(open) > 0) {
            throw new BusinessRuleException(
                    "RECEIPT_DISCREPANCY_EXCEEDS_OPEN_QUANTITY",
                    "Inspected and short-delivered total (" + accountedTotal + ") exceeds remaining open quantity (" + open + ")"
            );
        }

        this.receivedQuantity = MoneyConstants.normalizeStorageAmount(this.receivedQuantity.add(stockAdded));
        this.rejectedQuantity = MoneyConstants.normalizeStorageAmount(this.rejectedQuantity.add(rejected));
        this.shortDeliveredQuantity = MoneyConstants.normalizeStorageAmount(
                this.shortDeliveredQuantity.add(shortDelivered)
        );
    }

    private BigDecimal nonNegative(BigDecimal raw, String field) {
        BigDecimal value = MoneyConstants.normalizeStorageAmount(raw != null ? raw : BigDecimal.ZERO);
        if (value.compareTo(BigDecimal.ZERO) < 0) {
            throw new BusinessRuleException("INVALID_QUANTITY", field + " must not be negative");
        }
        return value;
    }

    public UUID getPurchaseOrderId() {
        return purchaseOrderId;
    }

    public UUID getPurchaseRequestItemId() {
        return purchaseRequestItemId;
    }

    public UUID getProductVariantId() {
        return productVariantId;
    }

    public String getSkuSnapshot() {
        return skuSnapshot;
    }

    public String getSupplierSkuSnapshot() {
        return supplierSkuSnapshot;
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

    public BigDecimal getReceivedQuantity() {
        return receivedQuantity;
    }

    public BigDecimal getRejectedQuantity() {
        return rejectedQuantity;
    }

    public BigDecimal getShortDeliveredQuantity() {
        return shortDeliveredQuantity;
    }

    public BigDecimal getUnitPrice() {
        return unitPrice;
    }

    public BigDecimal getLineTotal() {
        return lineTotal;
    }

    public String getNotes() {
        return notes;
    }
}

