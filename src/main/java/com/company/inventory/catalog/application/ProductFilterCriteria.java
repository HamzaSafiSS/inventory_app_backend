package com.company.inventory.catalog.application;

import com.company.inventory.common.api.BaseFilterCriteria;

import java.util.UUID;

public class ProductFilterCriteria extends BaseFilterCriteria {

    private UUID categoryId;
    private String brand;

    public UUID getCategoryId() {
        return categoryId;
    }

    public void setCategoryId(UUID categoryId) {
        this.categoryId = categoryId;
    }

    public String getBrand() {
        return brand;
    }

    public void setBrand(String brand) {
        this.brand = brand;
    }
}

