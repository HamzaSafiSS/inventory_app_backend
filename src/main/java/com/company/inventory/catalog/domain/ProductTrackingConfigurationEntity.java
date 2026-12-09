package com.company.inventory.catalog.domain;

import com.company.inventory.common.domain.TenantScopedEntity;
import com.company.inventory.common.exception.BusinessRuleException;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "product_tracking_configurations")
public class ProductTrackingConfigurationEntity extends TenantScopedEntity {

    @Column(name = "product_variant_id", nullable = false, unique = true)
    private UUID productVariantId;

    @Column(name = "quantity_tracking_enabled", nullable = false)
    private boolean quantityTrackingEnabled;

    @Column(name = "serial_tracking_enabled", nullable = false)
    private boolean serialTrackingEnabled;

    @Column(name = "batch_tracking_enabled", nullable = false)
    private boolean batchTrackingEnabled;

    @Column(name = "expiry_tracking_enabled", nullable = false)
    private boolean expiryTrackingEnabled;

    protected ProductTrackingConfigurationEntity() {
    }

    public ProductTrackingConfigurationEntity(
            UUID companyId,
            UUID productVariantId,
            boolean quantityTrackingEnabled,
            boolean serialTrackingEnabled,
            boolean batchTrackingEnabled,
            boolean expiryTrackingEnabled
    ) {
        assignCompanyId(companyId);
        this.productVariantId = Objects.requireNonNull(productVariantId, "productVariantId is required");
        applyFlags(quantityTrackingEnabled, serialTrackingEnabled, batchTrackingEnabled, expiryTrackingEnabled);
    }

    public void updateTracking(
            boolean quantityTrackingEnabled,
            boolean serialTrackingEnabled,
            boolean batchTrackingEnabled,
            boolean expiryTrackingEnabled
    ) {
        applyFlags(quantityTrackingEnabled, serialTrackingEnabled, batchTrackingEnabled, expiryTrackingEnabled);
    }

    private void applyFlags(
            boolean quantityTrackingEnabled,
            boolean serialTrackingEnabled,
            boolean batchTrackingEnabled,
            boolean expiryTrackingEnabled
    ) {
        validateCompatibility(
                quantityTrackingEnabled,
                serialTrackingEnabled,
                batchTrackingEnabled,
                expiryTrackingEnabled
        );
        this.quantityTrackingEnabled = quantityTrackingEnabled;
        this.serialTrackingEnabled = serialTrackingEnabled;
        this.batchTrackingEnabled = batchTrackingEnabled;
        this.expiryTrackingEnabled = expiryTrackingEnabled;
    }

    /**
     * Enforces approved tracking compatibility matrix:
     * quantity tracking must always remain enabled; serial and batch are independent;
     * expiry tracking requires batch tracking to be enabled.
     */
    public static void validateCompatibility(
            boolean quantityTrackingEnabled,
            boolean serialTrackingEnabled,
            boolean batchTrackingEnabled,
            boolean expiryTrackingEnabled
    ) {
        if (!quantityTrackingEnabled) {
            throw new BusinessRuleException(
                    "INVALID_TRACKING_CONFIGURATION",
                    "Quantity tracking must remain enabled for all product variants"
            );
        }
        if (expiryTrackingEnabled && !batchTrackingEnabled) {
            throw new BusinessRuleException(
                    "INVALID_TRACKING_CONFIGURATION",
                    "Expiry date tracking requires batch tracking to be enabled"
            );
        }
    }

    public UUID getProductVariantId() {
        return productVariantId;
    }

    public boolean isQuantityTrackingEnabled() {
        return quantityTrackingEnabled;
    }

    public boolean isSerialTrackingEnabled() {
        return serialTrackingEnabled;
    }

    public boolean isBatchTrackingEnabled() {
        return batchTrackingEnabled;
    }

    public boolean isExpiryTrackingEnabled() {
        return expiryTrackingEnabled;
    }
}

