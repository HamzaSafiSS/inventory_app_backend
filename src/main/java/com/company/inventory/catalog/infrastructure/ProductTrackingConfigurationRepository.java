package com.company.inventory.catalog.infrastructure;

import com.company.inventory.catalog.domain.ProductTrackingConfigurationEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface ProductTrackingConfigurationRepository extends JpaRepository<ProductTrackingConfigurationEntity, UUID> {

    Optional<ProductTrackingConfigurationEntity> findByCompanyIdAndProductVariantId(
            UUID companyId,
            UUID productVariantId
    );

    List<ProductTrackingConfigurationEntity> findAllByCompanyIdAndProductVariantIdIn(
            UUID companyId,
            Collection<UUID> productVariantIds
    );
}

