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
@Table(name = "purchase_request_items")
public class PurchaseRequestItemEntity extends TenantScopedEntity {

    @Column(name = "purchase_request_id", nullable = false)
    private UUID purchaseRequestId;

    @Column(name = "product_variant_id", nullable = false)
    private UUID productVariantId;

    @Column(name = "preferred_supplier_id")
    private UUID preferredSupplierId;

    @Column(name = "sku_snapshot", nullable = false, length = 100)
    private String skuSnapshot;

    @Column(name = "product_name_snapshot", nullable = false, length = 255)
    private String productNameSnapshot;

    @Column(name = "variant_name_snapshot", nullable = false, length = 255)
    private String variantNameSnapshot;

    @Column(
            name = "requested_quantity",
            nullable = false,
            precision = MoneyConstants.DATABASE_PRECISION,
            scale = MoneyConstants.DATABASE_SCALE
    )
    private BigDecimal requestedQuantity;

    @Column(
            name = "converted_quantity",
            nullable = false,
            precision = MoneyConstants.DATABASE_PRECISION,
            scale = MoneyConstants.DATABASE_SCALE
    )
    private BigDecimal convertedQuantity;

    @Column(
            name = "estimated_unit_price",
            precision = MoneyConstants.DATABASE_PRECISION,
            scale = MoneyConstants.DATABASE_SCALE
    )
    private BigDecimal estimatedUnitPrice;

    @Column(name = "currency", nullable = false, length = 3)
    private String currency;

    @Column(name = "notes", columnDefinition = "TEXT")
    private String notes;

    protected PurchaseRequestItemEntity() {
    }

    public PurchaseRequestItemEntity(
            UUID companyId,
            UUID purchaseRequestId,
            UUID productVariantId,
            UUID preferredSupplierId,
            String skuSnapshot,
            String productNameSnapshot,
            String variantNameSnapshot,
            BigDecimal requestedQuantity,
            BigDecimal estimatedUnitPrice,
            String currency,
            String notes
    ) {
        assignCompanyId(companyId);
        this.purchaseRequestId = Objects.requireNonNull(purchaseRequestId, "purchaseRequestId is required");
        this.productVariantId = Objects.requireNonNull(productVariantId, "productVariantId is required");
        this.preferredSupplierId = preferredSupplierId;
        this.skuSnapshot = Objects.requireNonNull(skuSnapshot, "skuSnapshot is required");
        this.productNameSnapshot = Objects.requireNonNull(productNameSnapshot, "productNameSnapshot is required");
        this.variantNameSnapshot = Objects.requireNonNull(variantNameSnapshot, "variantNameSnapshot is required");

        BigDecimal req = MoneyConstants.normalizeStorageAmount(requestedQuantity);
        if (req == null || req.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessRuleException("INVALID_QUANTITY", "requestedQuantity must be greater than zero");
        }
        this.requestedQuantity = req;
        this.convertedQuantity = MoneyConstants.normalizeStorageAmount(BigDecimal.ZERO);
        if (estimatedUnitPrice != null) {
            BigDecimal est = MoneyConstants.normalizeStorageAmount(estimatedUnitPrice);
            if (est.compareTo(BigDecimal.ZERO) < 0) {
                throw new BusinessRuleException("INVALID_UNIT_PRICE", "estimatedUnitPrice must not be negative");
            }
            this.estimatedUnitPrice = est;
        }
        this.currency = currency != null ? currency : MoneyConstants.DEFAULT_CURRENCY_CODE;
        this.notes = notes;
    }

    public BigDecimal remainingConvertibleQuantity() {
        return MoneyConstants.normalizeStorageAmount(requestedQuantity.subtract(convertedQuantity).max(BigDecimal.ZERO));
    }

    public void recordConverted(BigDecimal rawQty) {
        BigDecimal qty = MoneyConstants.normalizeStorageAmount(rawQty);
        if (qty == null || qty.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessRuleException("INVALID_QUANTITY", "Converted quantity must be greater than zero");
        }
        BigDecimal remaining = remainingConvertibleQuantity();
        if (qty.compareTo(remaining) > 0) {
            throw new BusinessRuleException(
                    "CONVERSION_QUANTITY_EXCEEDED",
                    "Cannot convert " + qty + " units; only " + remaining + " remaining on purchase request item"
            );
        }
        this.convertedQuantity = MoneyConstants.normalizeStorageAmount(this.convertedQuantity.add(qty));
    }

    public UUID getPurchaseRequestId() {
        return purchaseRequestId;
    }

    public UUID getProductVariantId() {
        return productVariantId;
    }

    public UUID getPreferredSupplierId() {
        return preferredSupplierId;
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

    public BigDecimal getRequestedQuantity() {
        return requestedQuantity;
    }

    public BigDecimal getConvertedQuantity() {
        return convertedQuantity;
    }

    public BigDecimal getEstimatedUnitPrice() {
        return estimatedUnitPrice;
    }

    public String getCurrency() {
        return currency;
    }

    public String getNotes() {
        return notes;
    }
}

