package com.company.inventory.supplier.infrastructure;

import com.company.inventory.supplier.domain.SupplierProductEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface SupplierProductRepository extends JpaRepository<SupplierProductEntity, UUID> {

    List<SupplierProductEntity> findAllByCompanyIdAndSupplierIdOrderByCreatedAtAsc(UUID companyId, UUID supplierId);

    Optional<SupplierProductEntity> findByIdAndCompanyIdAndSupplierId(UUID id, UUID companyId, UUID supplierId);

    Optional<SupplierProductEntity> findByCompanyIdAndSupplierIdAndProductVariantId(
            UUID companyId,
            UUID supplierId,
            UUID productVariantId
    );

    boolean existsByCompanyIdAndSupplierIdAndProductVariantId(
            UUID companyId,
            UUID supplierId,
            UUID productVariantId
    );
}

