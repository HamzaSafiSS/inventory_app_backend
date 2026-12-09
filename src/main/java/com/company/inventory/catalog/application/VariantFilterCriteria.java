package com.company.inventory.catalog.application;

import com.company.inventory.common.api.BaseFilterCriteria;

import java.util.UUID;

public class VariantFilterCriteria extends BaseFilterCriteria {

    private UUID productId;
    private UUID categoryId;
    private String sku;

    public UUID getProductId() {
        return productId;
    }

    public void setProductId(UUID productId) {
        this.productId = productId;
    }

    public UUID getCategoryId() {
        return categoryId;
    }

    public void setCategoryId(UUID categoryId) {
        this.categoryId = categoryId;
    }

    public String getSku() {
        return sku;
    }

    public void setSku(String sku) {
        this.sku = sku;
    }
}

