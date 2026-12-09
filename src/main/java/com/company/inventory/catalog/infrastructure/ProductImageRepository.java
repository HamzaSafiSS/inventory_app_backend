package com.company.inventory.catalog.infrastructure;

import com.company.inventory.catalog.domain.ProductImageEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface ProductImageRepository extends JpaRepository<ProductImageEntity, UUID> {

    List<ProductImageEntity> findAllByCompanyIdAndProductIdOrderByDisplayOrderAscCreatedAtAsc(
            UUID companyId,
            UUID productId
    );

    Optional<ProductImageEntity> findByIdAndCompanyIdAndProductId(UUID id, UUID companyId, UUID productId);
}

