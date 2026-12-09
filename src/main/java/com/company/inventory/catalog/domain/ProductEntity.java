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
@Table(name = "products")
public class ProductEntity extends TenantScopedEntity {

    @Column(name = "category_id", nullable = false)
    private UUID categoryId;

    @Column(name = "product_name", nullable = false, length = 200)
    private String productName;

    @Column(name = "description", columnDefinition = "TEXT")
    private String description;

    @Column(name = "brand", length = 120)
    private String brand;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private CatalogStatus status;

    protected ProductEntity() {
    }

    public ProductEntity(
            UUID companyId,
            UUID categoryId,
            String productName,
            String description,
            String brand
    ) {
        assignCompanyId(companyId);
        this.categoryId = Objects.requireNonNull(categoryId, "categoryId is required");
        this.productName = Objects.requireNonNull(productName, "productName is required");
        this.description = description;
        this.brand = brand;
        this.status = CatalogStatus.ACTIVE;
    }

    public void update(
            UUID categoryId,
            String productName,
            String description,
            String brand,
            CatalogStatus status
    ) {
        if (categoryId != null) {
            this.categoryId = categoryId;
        }
        if (productName != null && !productName.isBlank()) {
            this.productName = productName.trim();
        }
        if (description != null) {
            this.description = description.trim();
        }
        if (brand != null) {
            this.brand = brand.trim();
        }
        if (status != null) {
            this.status = status;
        }
    }

    public UUID getCategoryId() {
        return categoryId;
    }

    public String getProductName() {
        return productName;
    }

    public String getDescription() {
        return description;
    }

    public String getBrand() {
        return brand;
    }

    public CatalogStatus getStatus() {
        return status;
    }
}

