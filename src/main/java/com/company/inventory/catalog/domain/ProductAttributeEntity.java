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
@Table(name = "product_attributes")
public class ProductAttributeEntity extends TenantScopedEntity {

    @Column(name = "attribute_name", nullable = false, length = 120)
    private String attributeName;

    @Enumerated(EnumType.STRING)
    @Column(name = "attribute_type", nullable = false, length = 30)
    private AttributeType attributeType;

    @Column(name = "description", columnDefinition = "TEXT")
    private String description;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private CatalogStatus status;

    protected ProductAttributeEntity() {
    }

    public ProductAttributeEntity(
            UUID companyId,
            String attributeName,
            AttributeType attributeType,
            String description
    ) {
        assignCompanyId(companyId);
        this.attributeName = Objects.requireNonNull(attributeName, "attributeName is required");
        this.attributeType = Objects.requireNonNull(attributeType, "attributeType is required");
        this.description = description;
        this.status = CatalogStatus.ACTIVE;
    }

    public void update(
            String attributeName,
            AttributeType attributeType,
            String description,
            CatalogStatus status
    ) {
        if (attributeName != null && !attributeName.isBlank()) {
            this.attributeName = attributeName.trim();
        }
        if (attributeType != null) {
            this.attributeType = attributeType;
        }
        if (description != null) {
            this.description = description.trim();
        }
        if (status != null) {
            this.status = status;
        }
    }

    public String getAttributeName() {
        return attributeName;
    }

    public AttributeType getAttributeType() {
        return attributeType;
    }

    public String getDescription() {
        return description;
    }

    public CatalogStatus getStatus() {
        return status;
    }
}

