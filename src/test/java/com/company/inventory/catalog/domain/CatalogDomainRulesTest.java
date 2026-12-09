package com.company.inventory.catalog.domain;

import com.company.inventory.common.exception.BusinessRuleException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CatalogDomainRulesTest {

    @Test
    void trackingConfigurationEnforcesCompatibilityMatrix() {
        assertThatThrownBy(() -> ProductTrackingConfigurationEntity.validateCompatibility(false, false, false, false))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("Quantity tracking must remain enabled");

        assertThatThrownBy(() -> ProductTrackingConfigurationEntity.validateCompatibility(true, false, false, true))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("Expiry date tracking requires batch tracking");

        ProductTrackingConfigurationEntity valid = new ProductTrackingConfigurationEntity(
                UUID.randomUUID(),
                UUID.randomUUID(),
                true,
                true,
                true,
                true
        );
        assertThat(valid.isQuantityTrackingEnabled()).isTrue();
        assertThat(valid.isSerialTrackingEnabled()).isTrue();
        assertThat(valid.isBatchTrackingEnabled()).isTrue();
        assertThat(valid.isExpiryTrackingEnabled()).isTrue();
    }

    @Test
    void productVariantNormalizesMonetaryPrecisionAndRejectsNegativeSellingPrice() {
        UUID companyId = UUID.randomUUID();
        UUID productId = UUID.randomUUID();
        UUID uomId = UUID.randomUUID();

        assertThatThrownBy(() -> new ProductVariantEntity(
                companyId, productId, "SKU-1", "Variant", null, new BigDecimal("-0.01"), "ETB", uomId
        )).isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("Selling price must not be negative");

        ProductVariantEntity variant = new ProductVariantEntity(
                companyId, productId, "SKU-1", "Variant", null, new BigDecimal("149.99556"), null, uomId
        );
        assertThat(variant.getSellingPrice()).isEqualByComparingTo("149.9956");
        assertThat(variant.getCurrency()).isEqualTo("ETB");
        assertThat(variant.getStatus()).isEqualTo(CatalogStatus.ACTIVE);
    }
}

