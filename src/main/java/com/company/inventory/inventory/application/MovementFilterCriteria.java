package com.company.inventory.inventory.application;

import com.company.inventory.common.api.BaseFilterCriteria;

import java.util.UUID;

public class MovementFilterCriteria extends BaseFilterCriteria {

    private UUID productVariantId;
    private String movementType;
    private String referenceType;

    public UUID getProductVariantId() {
        return productVariantId;
    }

    public void setProductVariantId(UUID productVariantId) {
        this.productVariantId = productVariantId;
    }

    public String getMovementType() {
        return movementType;
    }

    public void setMovementType(String movementType) {
        this.movementType = movementType;
    }

    public String getReferenceType() {
        return referenceType;
    }

    public void setReferenceType(String referenceType) {
        this.referenceType = referenceType;
    }
}

