package com.company.inventory.catalog.infrastructure;

import com.company.inventory.catalog.domain.UnitOfMeasureEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface UnitOfMeasureRepository extends JpaRepository<UnitOfMeasureEntity, UUID> {

    List<UnitOfMeasureEntity> findAllByCompanyIdOrderByUnitNameAsc(UUID companyId);

    Optional<UnitOfMeasureEntity> findByIdAndCompanyId(UUID id, UUID companyId);

    boolean existsByCompanyIdAndUnitNameIgnoreCase(UUID companyId, String unitName);

    boolean existsByCompanyIdAndUnitSymbolIgnoreCase(UUID companyId, String unitSymbol);
}

