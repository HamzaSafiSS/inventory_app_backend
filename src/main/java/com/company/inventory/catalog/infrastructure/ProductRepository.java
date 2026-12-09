package com.company.inventory.catalog.infrastructure;

import com.company.inventory.catalog.domain.ProductEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface ProductRepository extends JpaRepository<ProductEntity, UUID>, JpaSpecificationExecutor<ProductEntity> {

    Optional<ProductEntity> findByIdAndCompanyId(UUID id, UUID companyId);

    List<ProductEntity> findAllByCompanyIdAndIdIn(UUID companyId, Collection<UUID> ids);
}

