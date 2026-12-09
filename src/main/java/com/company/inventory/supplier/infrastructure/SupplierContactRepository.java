package com.company.inventory.supplier.infrastructure;

import com.company.inventory.supplier.domain.SupplierContactEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface SupplierContactRepository extends JpaRepository<SupplierContactEntity, UUID> {

    List<SupplierContactEntity> findAllByCompanyIdAndSupplierIdOrderByIsPrimaryContactDescCreatedAtAsc(
            UUID companyId,
            UUID supplierId
    );

    Optional<SupplierContactEntity> findByIdAndCompanyIdAndSupplierId(UUID id, UUID companyId, UUID supplierId);

    Optional<SupplierContactEntity> findByCompanyIdAndSupplierIdAndIsPrimaryContactTrue(UUID companyId, UUID supplierId);
}

