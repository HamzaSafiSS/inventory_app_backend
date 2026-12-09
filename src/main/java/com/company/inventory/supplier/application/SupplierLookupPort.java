package com.company.inventory.supplier.application;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

/**
 * Public cross-module lookup contract for suppliers and supplier-product mappings.
 * Allows procurement and reporting modules to verify supplier ownership without bypassing
 * {@code supplier} module boundaries.
 */
public interface SupplierLookupPort {

    Optional<SupplierSummary> findSupplier(UUID companyId, UUID supplierId);

    SupplierSummary requireSupplier(UUID companyId, UUID supplierId);

    SupplierSummary requireActiveSupplier(UUID companyId, UUID supplierId);

    Optional<SupplierProductSummary> findSupplierProduct(UUID companyId, UUID supplierId, UUID productVariantId);

    record SupplierSummary(
            UUID supplierId,
            UUID companyId,
            String supplierCode,
            String supplierName,
            String email,
            String phoneNumber,
            String status
    ) {
    }

    record SupplierProductSummary(
            UUID mappingId,
            UUID companyId,
            UUID supplierId,
            UUID productVariantId,
            String supplierSku,
            BigDecimal lastPurchasePrice,
            String currency,
            boolean isPreferredSupplier,
            String status
    ) {
    }
}

