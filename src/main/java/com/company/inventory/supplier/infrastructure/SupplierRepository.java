package com.company.inventory.supplier.infrastructure;

import com.company.inventory.supplier.domain.SupplierEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.Optional;
import java.util.UUID;

interface SupplierRepository
        extends JpaRepository<SupplierEntity, UUID>, JpaSpecificationExecutor<SupplierEntity> {

    Optional<SupplierEntity> findByIdAndCompanyId(UUID id, UUID companyId);

    boolean existsByCompanyIdAndSupplierCodeIgnoreCase(UUID companyId, String supplierCode);
}

