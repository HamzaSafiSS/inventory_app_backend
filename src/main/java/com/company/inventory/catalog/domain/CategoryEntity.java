package com.company.inventory.catalog.domain;

import com.company.inventory.common.domain.TenantScopedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "categories")
public class CategoryEntity extends TenantScopedEntity {

    @Column(name = "parent_category_id")
    private UUID parentCategoryId;

    @Column(name = "category_name", nullable = false, length = 150)
    private String categoryName;

    @Column(name = "description", columnDefinition = "TEXT")
    private String description;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private CatalogStatus status;

    protected CategoryEntity() {
    }

    public CategoryEntity(
            UUID companyId,
            UUID parentCategoryId,
            String categoryName,
            String description
    ) {
        assignCompanyId(companyId);
        this.parentCategoryId = parentCategoryId;
        this.categoryName = Objects.requireNonNull(categoryName, "categoryName is required");
        this.description = description;
        this.status = CatalogStatus.ACTIVE;
    }

    public void update(
            UUID parentCategoryId,
            boolean updateParent,
            String categoryName,
            String description,
            CatalogStatus status
    ) {
        if (updateParent) {
            this.parentCategoryId = parentCategoryId;
        }
        if (categoryName != null && !categoryName.isBlank()) {
            this.categoryName = categoryName.trim();
        }
        if (description != null) {
            this.description = description.trim();
        }
        if (status != null) {
            this.status = status;
        }
    }

    public UUID getParentCategoryId() {
        return parentCategoryId;
    }

    public String getCategoryName() {
        return categoryName;
    }

    public String getDescription() {
        return description;
    }

    public CatalogStatus getStatus() {
        return status;
    }
}

