package com.company.inventory.catalog.infrastructure;

import com.company.inventory.catalog.domain.CatalogStatus;
import com.company.inventory.catalog.domain.CategoryEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface CategoryRepository extends JpaRepository<CategoryEntity, UUID> {

    List<CategoryEntity> findAllByCompanyIdOrderByCategoryNameAsc(UUID companyId);

    Optional<CategoryEntity> findByIdAndCompanyId(UUID id, UUID companyId);

    boolean existsByCompanyIdAndParentCategoryIdAndCategoryNameIgnoreCase(
            UUID companyId,
            UUID parentCategoryId,
            String categoryName
    );

    boolean existsByCompanyIdAndParentCategoryIdIsNullAndCategoryNameIgnoreCase(
            UUID companyId,
            String categoryName
    );

    boolean existsByCompanyIdAndParentCategoryIdAndStatus(
            UUID companyId,
            UUID parentCategoryId,
            CatalogStatus status
    );
}

