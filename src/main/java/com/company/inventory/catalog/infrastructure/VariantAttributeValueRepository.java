package com.company.inventory.catalog.infrastructure;

import com.company.inventory.catalog.domain.VariantAttributeValueEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface VariantAttributeValueRepository extends JpaRepository<VariantAttributeValueEntity, UUID> {

    List<VariantAttributeValueEntity> findAllByCompanyIdAndProductVariantId(UUID companyId, UUID productVariantId);

    List<VariantAttributeValueEntity> findAllByCompanyIdAndProductVariantIdIn(
            UUID companyId,
            Collection<UUID> productVariantIds
    );

    Optional<VariantAttributeValueEntity> findByCompanyIdAndProductVariantIdAndProductAttributeId(
            UUID companyId,
            UUID productVariantId,
            UUID productAttributeId
    );
}

