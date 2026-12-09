package com.company.inventory.catalog.application;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Public cross-module lookup contract for catalog product variants.
 * Allows supplier, procurement, inventory, and order modules to verify variant ownership and pricing
 * without bypassing catalog module boundaries.
 */
public interface CatalogLookupPort {

    Optional<ProductVariantSummary> findVariant(UUID companyId, UUID variantId);

    Map<UUID, ProductVariantSummary> findVariants(UUID companyId, Collection<UUID> variantIds);

    ProductVariantSummary requireVariant(UUID companyId, UUID variantId);

    ProductVariantSummary requireActiveVariant(UUID companyId, UUID variantId);

    Optional<TrackingConfigurationSummary> findTrackingConfiguration(UUID companyId, UUID variantId);

    TrackingConfigurationSummary requireTrackingConfiguration(UUID companyId, UUID variantId);

    record ProductVariantSummary(
            UUID variantId,
            UUID companyId,
            UUID productId,
            String sku,
            String variantName,
            String productName,
            BigDecimal sellingPrice,
            String currency,
            UUID unitOfMeasureId,
            String status
    ) {
    }

    record TrackingConfigurationSummary(
            UUID productVariantId,
            boolean quantityTrackingEnabled,
            boolean serialTrackingEnabled,
            boolean batchTrackingEnabled,
            boolean expiryTrackingEnabled
    ) {
    }
}

