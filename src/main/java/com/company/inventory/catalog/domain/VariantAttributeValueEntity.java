package com.company.inventory.catalog.domain;

import com.company.inventory.common.domain.TenantScopedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "variant_attribute_values")
public class VariantAttributeValueEntity extends TenantScopedEntity {

    @Column(name = "product_variant_id", nullable = false)
    private UUID productVariantId;

    @Column(name = "product_attribute_id", nullable = false)
    private UUID productAttributeId;

    @Column(name = "attribute_value", nullable = false, length = 255)
    private String attributeValue;

    protected VariantAttributeValueEntity() {
    }

    public VariantAttributeValueEntity(
            UUID companyId,
            UUID productVariantId,
            UUID productAttributeId,
            String attributeValue
    ) {
        assignCompanyId(companyId);
        this.productVariantId = Objects.requireNonNull(productVariantId, "productVariantId is required");
        this.productAttributeId = Objects.requireNonNull(productAttributeId, "productAttributeId is required");
        this.attributeValue = Objects.requireNonNull(attributeValue, "attributeValue is required");
    }

    public void updateValue(String attributeValue) {
        this.attributeValue = Objects.requireNonNull(attributeValue, "attributeValue is required").trim();
    }

    public UUID getProductVariantId() {
        return productVariantId;
    }

    public UUID getProductAttributeId() {
        return productAttributeId;
    }

    public String getAttributeValue() {
        return attributeValue;
    }
}

