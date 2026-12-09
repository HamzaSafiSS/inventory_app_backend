package com.company.inventory.catalog.infrastructure;

import com.company.inventory.catalog.domain.ProductVariantEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface ProductVariantRepository
        extends JpaRepository<ProductVariantEntity, UUID>, JpaSpecificationExecutor<ProductVariantEntity> {

    Optional<ProductVariantEntity> findByIdAndCompanyId(UUID id, UUID companyId);

    List<ProductVariantEntity> findAllByCompanyIdAndIdIn(UUID companyId, Collection<UUID> ids);

    List<ProductVariantEntity> findAllByCompanyIdAndProductIdOrderBySkuAsc(UUID companyId, UUID productId);

    boolean existsByCompanyIdAndSkuIgnoreCase(UUID companyId, String sku);

    boolean existsByCompanyIdAndBarcodeIgnoreCase(UUID companyId, String barcode);
}

