package com.company.inventory.catalog.domain;

import com.company.inventory.common.domain.MoneyConstants;
import com.company.inventory.common.domain.TenantScopedEntity;
import com.company.inventory.common.exception.BusinessRuleException;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "product_variants")
public class ProductVariantEntity extends TenantScopedEntity {

    @Column(name = "product_id", nullable = false)
    private UUID productId;

    @Column(name = "sku", nullable = false, length = 100)
    private String sku;

    @Column(name = "variant_name", nullable = false, length = 200)
    private String variantName;

    @Column(name = "barcode", length = 100)
    private String barcode;

    @Column(name = "selling_price", nullable = false, precision = MoneyConstants.DATABASE_PRECISION, scale = MoneyConstants.DATABASE_SCALE)
    private BigDecimal sellingPrice;

    @Column(name = "currency", nullable = false, length = 3)
    private String currency;

    @Column(name = "unit_of_measure_id", nullable = false)
    private UUID unitOfMeasureId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private CatalogStatus status;

    protected ProductVariantEntity() {
    }

    public ProductVariantEntity(
            UUID companyId,
            UUID productId,
            String sku,
            String variantName,
            String barcode,
            BigDecimal sellingPrice,
            String currency,
            UUID unitOfMeasureId
    ) {
        assignCompanyId(companyId);
        this.productId = Objects.requireNonNull(productId, "productId is required");
        this.sku = Objects.requireNonNull(sku, "sku is required");
        this.variantName = Objects.requireNonNull(variantName, "variantName is required");
        this.barcode = barcode;
        setValidatedSellingPrice(sellingPrice);
        this.currency = currency != null && !currency.isBlank() ? currency : MoneyConstants.DEFAULT_CURRENCY_CODE;
        this.unitOfMeasureId = Objects.requireNonNull(unitOfMeasureId, "unitOfMeasureId is required");
        this.status = CatalogStatus.ACTIVE;
    }

    public void update(
            String sku,
            String variantName,
            String barcode,
            boolean updateBarcode,
            BigDecimal sellingPrice,
            UUID unitOfMeasureId,
            CatalogStatus status
    ) {
        if (sku != null && !sku.isBlank()) {
            this.sku = sku.trim();
        }
        if (variantName != null && !variantName.isBlank()) {
            this.variantName = variantName.trim();
        }
        if (updateBarcode) {
            this.barcode = barcode;
        }
        if (sellingPrice != null) {
            setValidatedSellingPrice(sellingPrice);
        }
        if (unitOfMeasureId != null) {
            this.unitOfMeasureId = unitOfMeasureId;
        }
        if (status != null) {
            this.status = status;
        }
    }

    private void setValidatedSellingPrice(BigDecimal rawPrice) {
        Objects.requireNonNull(rawPrice, "sellingPrice is required");
        if (rawPrice.compareTo(BigDecimal.ZERO) < 0) {
            throw new BusinessRuleException("NEGATIVE_SELLING_PRICE", "Selling price must not be negative");
        }
        this.sellingPrice = MoneyConstants.normalizeStorageAmount(rawPrice);
    }

    public UUID getProductId() {
        return productId;
    }

    public String getSku() {
        return sku;
    }

    public String getVariantName() {
        return variantName;
    }

    public String getBarcode() {
        return barcode;
    }

    public BigDecimal getSellingPrice() {
        return sellingPrice;
    }

    public String getCurrency() {
        return currency;
    }

    public UUID getUnitOfMeasureId() {
        return unitOfMeasureId;
    }

    public CatalogStatus getStatus() {
        return status;
    }
}

