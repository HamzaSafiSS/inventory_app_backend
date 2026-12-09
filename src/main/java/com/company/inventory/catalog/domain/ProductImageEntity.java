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
@Table(name = "product_images")
public class ProductImageEntity extends TenantScopedEntity {

    @Column(name = "product_id", nullable = false)
    private UUID productId;

    @Column(name = "image_url", nullable = false, length = 1000)
    private String imageUrl;

    @Enumerated(EnumType.STRING)
    @Column(name = "image_type", nullable = false, length = 30)
    private ProductImageType imageType;

    @Column(name = "alt_text", length = 255)
    private String altText;

    @Column(name = "display_order", nullable = false)
    private int displayOrder;

    protected ProductImageEntity() {
    }

    public ProductImageEntity(
            UUID companyId,
            UUID productId,
            String imageUrl,
            ProductImageType imageType,
            String altText,
            int displayOrder
    ) {
        assignCompanyId(companyId);
        this.productId = Objects.requireNonNull(productId, "productId is required");
        this.imageUrl = Objects.requireNonNull(imageUrl, "imageUrl is required");
        this.imageType = Objects.requireNonNull(imageType, "imageType is required");
        this.altText = altText;
        this.displayOrder = Math.max(0, displayOrder);
    }

    public void update(
            String imageUrl,
            ProductImageType imageType,
            String altText,
            Integer displayOrder
    ) {
        if (imageUrl != null && !imageUrl.isBlank()) {
            this.imageUrl = imageUrl.trim();
        }
        if (imageType != null) {
            this.imageType = imageType;
        }
        if (altText != null) {
            this.altText = altText.trim();
        }
        if (displayOrder != null) {
            this.displayOrder = Math.max(0, displayOrder);
        }
    }

    public UUID getProductId() {
        return productId;
    }

    public String getImageUrl() {
        return imageUrl;
    }

    public ProductImageType getImageType() {
        return imageType;
    }

    public String getAltText() {
        return altText;
    }

    public int getDisplayOrder() {
        return displayOrder;
    }
}

