package com.company.inventory.supplier.domain;

import com.company.inventory.common.domain.MoneyConstants;
import com.company.inventory.common.domain.TenantScopedEntity;
import com.company.inventory.common.exception.BusinessRuleException;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "supplier_products")
public class SupplierProductEntity extends TenantScopedEntity {

    @Column(name = "supplier_id", nullable = false)
    private UUID supplierId;

    @Column(name = "product_variant_id", nullable = false)
    private UUID productVariantId;

    @Column(name = "supplier_sku", length = 100)
    private String supplierSku;

    @Column(
            name = "last_purchase_price",
            precision = MoneyConstants.DATABASE_PRECISION,
            scale = MoneyConstants.DATABASE_SCALE
    )
    private BigDecimal lastPurchasePrice;

    @Column(name = "currency", nullable = false, length = 3)
    private String currency;

    @Column(name = "is_preferred_supplier", nullable = false)
    private boolean isPreferredSupplier;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private SupplierStatus status;

    protected SupplierProductEntity() {
    }

    public SupplierProductEntity(
            UUID companyId,
            UUID supplierId,
            UUID productVariantId,
            String supplierSku,
            BigDecimal lastPurchasePrice,
            String currency,
            boolean isPreferredSupplier
    ) {
        assignCompanyId(companyId);
        this.supplierId = Objects.requireNonNull(supplierId, "supplierId is required");
        this.productVariantId = Objects.requireNonNull(productVariantId, "productVariantId is required");
        this.supplierSku = supplierSku;
        this.lastPurchasePrice = normalizeValidatedPrice(lastPurchasePrice);
        this.currency = normalizeCurrency(currency);
        this.isPreferredSupplier = isPreferredSupplier;
        this.status = SupplierStatus.ACTIVE;
    }

    public void update(
            String supplierSku,
            boolean clearSupplierSku,
            BigDecimal lastPurchasePrice,
            boolean clearLastPurchasePrice,
            String currency,
            Boolean isPreferredSupplier,
            SupplierStatus status
    ) {
        if (clearSupplierSku) {
            this.supplierSku = null;
        } else if (supplierSku != null) {
            String trimmed = supplierSku.trim();
            this.supplierSku = trimmed.isEmpty() ? null : trimmed;
        }
        if (clearLastPurchasePrice) {
            this.lastPurchasePrice = null;
        } else if (lastPurchasePrice != null) {
            this.lastPurchasePrice = normalizeValidatedPrice(lastPurchasePrice);
        }
        if (currency != null && !currency.isBlank()) {
            this.currency = normalizeCurrency(currency);
        }
        if (isPreferredSupplier != null) {
            this.isPreferredSupplier = isPreferredSupplier;
        }
        if (status != null) {
            this.status = status;
            if (status == SupplierStatus.INACTIVE) {
                this.isPreferredSupplier = false;
            }
        }
    }

    private BigDecimal normalizeValidatedPrice(BigDecimal rawPrice) {
        if (rawPrice == null) {
            return null;
        }
        if (rawPrice.compareTo(BigDecimal.ZERO) < 0) {
            throw new BusinessRuleException(
                    "NEGATIVE_PURCHASE_PRICE",
                    "Last purchase price must not be negative"
            );
        }
        return MoneyConstants.normalizeStorageAmount(rawPrice);
    }

    private String normalizeCurrency(String rawCurrency) {
        if (rawCurrency == null || rawCurrency.isBlank()) {
            return MoneyConstants.DEFAULT_CURRENCY_CODE;
        }
        String normalized = rawCurrency.trim().toUpperCase(Locale.ROOT);
        if (normalized.length() != 3) {
            throw new BusinessRuleException("INVALID_CURRENCY_CODE", "Currency code must be a 3-letter ISO code");
        }
        return normalized;
    }

    public UUID getSupplierId() {
        return supplierId;
    }

    public UUID getProductVariantId() {
        return productVariantId;
    }

    public String getSupplierSku() {
        return supplierSku;
    }

    public BigDecimal getLastPurchasePrice() {
        return lastPurchasePrice;
    }

    public String getCurrency() {
        return currency;
    }

    public boolean isPreferredSupplier() {
        return isPreferredSupplier;
    }

    public SupplierStatus getStatus() {
        return status;
    }
}

