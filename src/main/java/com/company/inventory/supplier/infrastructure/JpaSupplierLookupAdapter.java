package com.company.inventory.supplier.infrastructure;

import com.company.inventory.catalog.application.CatalogLookupPort;
import com.company.inventory.common.exception.BusinessRuleException;
import com.company.inventory.common.exception.ResourceNotFoundException;
import com.company.inventory.supplier.application.SupplierLookupPort;
import com.company.inventory.supplier.domain.SupplierEntity;
import com.company.inventory.supplier.domain.SupplierProductEntity;
import com.company.inventory.supplier.domain.SupplierStatus;
import com.company.inventory.tenant.application.TenantContextPort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;

@Service
class JpaSupplierLookupAdapter implements SupplierLookupPort {

    private final SupplierRepository supplierRepository;
    private final SupplierProductRepository supplierProductRepository;
    private final CatalogLookupPort catalogLookupPort;
    private final TenantContextPort tenantContextPort;

    JpaSupplierLookupAdapter(
            SupplierRepository supplierRepository,
            SupplierProductRepository supplierProductRepository,
            CatalogLookupPort catalogLookupPort,
            TenantContextPort tenantContextPort
    ) {
        this.supplierRepository = supplierRepository;
        this.supplierProductRepository = supplierProductRepository;
        this.catalogLookupPort = catalogLookupPort;
        this.tenantContextPort = tenantContextPort;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<SupplierSummary> findSupplier(UUID companyId, UUID supplierId) {
        tenantContextPort.applyTransactionTenantContext(companyId);
        return supplierRepository.findByIdAndCompanyId(supplierId, companyId).map(this::toSummary);
    }

    @Override
    @Transactional(readOnly = true)
    public SupplierSummary requireSupplier(UUID companyId, UUID supplierId) {
        return findSupplier(companyId, supplierId)
                .orElseThrow(() -> new ResourceNotFoundException("Supplier", supplierId));
    }

    @Override
    @Transactional(readOnly = true)
    public SupplierSummary requireActiveSupplier(UUID companyId, UUID supplierId) {
        SupplierSummary summary = requireSupplier(companyId, supplierId);
        if (!SupplierStatus.ACTIVE.name().equals(summary.status())) {
            throw new BusinessRuleException("SUPPLIER_NOT_ACTIVE", "Supplier must be ACTIVE");
        }
        return summary;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<SupplierProductSummary> findSupplierProduct(
            UUID companyId,
            UUID supplierId,
            UUID productVariantId
    ) {
        tenantContextPort.applyTransactionTenantContext(companyId);
        catalogLookupPort.findVariant(companyId, productVariantId);
        return supplierProductRepository
                .findByCompanyIdAndSupplierIdAndProductVariantId(companyId, supplierId, productVariantId)
                .map(this::toProductSummary);
    }

    private SupplierSummary toSummary(SupplierEntity entity) {
        return new SupplierSummary(
                entity.getId(),
                entity.getCompanyId(),
                entity.getSupplierCode(),
                entity.getSupplierName(),
                entity.getEmail(),
                entity.getPhoneNumber(),
                entity.getStatus().name()
        );
    }

    private SupplierProductSummary toProductSummary(SupplierProductEntity entity) {
        return new SupplierProductSummary(
                entity.getId(),
                entity.getCompanyId(),
                entity.getSupplierId(),
                entity.getProductVariantId(),
                entity.getSupplierSku(),
                entity.getLastPurchasePrice(),
                entity.getCurrency(),
                entity.isPreferredSupplier(),
                entity.getStatus().name()
        );
    }
}

