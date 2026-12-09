package com.company.inventory.catalog.infrastructure;

import com.company.inventory.catalog.domain.ProductAttributeEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface ProductAttributeRepository extends JpaRepository<ProductAttributeEntity, UUID> {

    List<ProductAttributeEntity> findAllByCompanyIdOrderByAttributeNameAsc(UUID companyId);

    Optional<ProductAttributeEntity> findByIdAndCompanyId(UUID id, UUID companyId);

    boolean existsByCompanyIdAndAttributeNameIgnoreCase(UUID companyId, String attributeName);
}

