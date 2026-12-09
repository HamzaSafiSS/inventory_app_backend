package com.company.inventory.catalog.application;

import com.company.inventory.common.api.PagedResponse;
import com.company.inventory.common.application.security.AuthenticatedPrincipal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.data.domain.Pageable;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Public application interface for the {@code catalog} module.
 */
public interface CatalogService {

    // Categories
    List<CategoryView> listCategories(AuthenticatedPrincipal principal, String status, String search);

    CategoryView createCategory(AuthenticatedPrincipal principal, CreateCategoryCommand command, String ipAddress);

    CategoryView getCategory(AuthenticatedPrincipal principal, UUID categoryId);

    CategoryView updateCategory(
            AuthenticatedPrincipal principal,
            UUID categoryId,
            UpdateCategoryCommand command,
            String ipAddress
    );

    // Units of measure
    List<UnitOfMeasureView> listUnitsOfMeasure(AuthenticatedPrincipal principal, String status, String search);

    UnitOfMeasureView createUnitOfMeasure(
            AuthenticatedPrincipal principal,
            CreateUnitOfMeasureCommand command,
            String ipAddress
    );

    UnitOfMeasureView getUnitOfMeasure(AuthenticatedPrincipal principal, UUID unitId);

    UnitOfMeasureView updateUnitOfMeasure(
            AuthenticatedPrincipal principal,
            UUID unitId,
            UpdateUnitOfMeasureCommand command,
            String ipAddress
    );

    // Products
    PagedResponse<ProductView> listProducts(
            AuthenticatedPrincipal principal,
            ProductFilterCriteria criteria,
            Pageable pageable
    );

    ProductView createProduct(AuthenticatedPrincipal principal, CreateProductCommand command, String ipAddress);

    ProductDetailView getProduct(AuthenticatedPrincipal principal, UUID productId);

    ProductView updateProduct(
            AuthenticatedPrincipal principal,
            UUID productId,
            UpdateProductCommand command,
            String ipAddress
    );

    ProductView updateProductStatus(
            AuthenticatedPrincipal principal,
            UUID productId,
            String targetStatus,
            String ipAddress
    );

    // Variants
    PagedResponse<ProductVariantView> listVariants(
            AuthenticatedPrincipal principal,
            VariantFilterCriteria criteria,
            Pageable pageable
    );

    List<ProductVariantView> listProductVariants(AuthenticatedPrincipal principal, UUID productId);

    ProductVariantView createVariant(
            AuthenticatedPrincipal principal,
            UUID productId,
            CreateProductVariantCommand command,
            String ipAddress
    );

    ProductVariantView getVariant(AuthenticatedPrincipal principal, UUID variantId);

    ProductVariantView updateVariant(
            AuthenticatedPrincipal principal,
            UUID variantId,
            UpdateProductVariantCommand command,
            String ipAddress
    );

    ProductVariantView updateVariantStatus(
            AuthenticatedPrincipal principal,
            UUID variantId,
            String targetStatus,
            String ipAddress
    );

    // Tracking configuration
    TrackingConfigurationView getTrackingConfiguration(AuthenticatedPrincipal principal, UUID variantId);

    TrackingConfigurationView updateTrackingConfiguration(
            AuthenticatedPrincipal principal,
            UUID variantId,
            TrackingConfigurationCommand command,
            String ipAddress
    );

    // Attributes & variant attribute values
    List<ProductAttributeView> listAttributes(AuthenticatedPrincipal principal, String status);

    ProductAttributeView createAttribute(
            AuthenticatedPrincipal principal,
            CreateProductAttributeCommand command,
            String ipAddress
    );

    ProductAttributeView updateAttribute(
            AuthenticatedPrincipal principal,
            UUID attributeId,
            UpdateProductAttributeCommand command,
            String ipAddress
    );

    List<VariantAttributeValueView> listVariantAttributeValues(AuthenticatedPrincipal principal, UUID variantId);

    VariantAttributeValueView upsertVariantAttributeValue(
            AuthenticatedPrincipal principal,
            UUID variantId,
            UUID attributeId,
            UpsertVariantAttributeValueCommand command,
            String ipAddress
    );

    void removeVariantAttributeValue(
            AuthenticatedPrincipal principal,
            UUID variantId,
            UUID attributeId,
            String ipAddress
    );

    // Product images
    List<ProductImageView> listProductImages(AuthenticatedPrincipal principal, UUID productId);

    ProductImageView addProductImage(
            AuthenticatedPrincipal principal,
            UUID productId,
            CreateProductImageCommand command,
            String ipAddress
    );

    ProductImageView updateProductImage(
            AuthenticatedPrincipal principal,
            UUID productId,
            UUID imageId,
            UpdateProductImageCommand command,
            String ipAddress
    );

    void deleteProductImage(
            AuthenticatedPrincipal principal,
            UUID productId,
            UUID imageId,
            String ipAddress
    );

    // Commands
    record CreateCategoryCommand(
            UUID parentCategoryId,
            @NotBlank(message = "categoryName is required") @Size(max = 150) String categoryName,
            @Size(max = 2000) String description
    ) {
    }

    record UpdateCategoryCommand(
            UUID parentCategoryId,
            Boolean clearParentCategory,
            @Size(max = 150) String categoryName,
            @Size(max = 2000) String description,
            String status
    ) {
    }

    record CreateUnitOfMeasureCommand(
            @NotBlank(message = "unitName is required") @Size(max = 100) String unitName,
            @NotBlank(message = "unitSymbol is required") @Size(max = 30) String unitSymbol,
            @Size(max = 2000) String description
    ) {
    }

    record UpdateUnitOfMeasureCommand(
            @Size(max = 100) String unitName,
            @Size(max = 30) String unitSymbol,
            @Size(max = 2000) String description,
            String status
    ) {
    }

    record CreateProductCommand(
            @NotNull(message = "categoryId is required") UUID categoryId,
            @NotBlank(message = "productName is required") @Size(max = 200) String productName,
            @Size(max = 5000) String description,
            @Size(max = 120) String brand
    ) {
    }

    record UpdateProductCommand(
            UUID categoryId,
            @Size(max = 200) String productName,
            @Size(max = 5000) String description,
            @Size(max = 120) String brand,
            String status
    ) {
    }

    record TrackingConfigurationCommand(
            @NotNull(message = "quantityTrackingEnabled is required") Boolean quantityTrackingEnabled,
            @NotNull(message = "serialTrackingEnabled is required") Boolean serialTrackingEnabled,
            @NotNull(message = "batchTrackingEnabled is required") Boolean batchTrackingEnabled,
            @NotNull(message = "expiryTrackingEnabled is required") Boolean expiryTrackingEnabled
    ) {
    }

    record VariantAttributeInput(
            @NotNull(message = "productAttributeId is required") UUID productAttributeId,
            @NotBlank(message = "attributeValue is required") @Size(max = 255) String attributeValue
    ) {
    }

    record CreateProductVariantCommand(
            @NotBlank(message = "sku is required") @Size(max = 100) String sku,
            @NotBlank(message = "variantName is required") @Size(max = 200) String variantName,
            @Size(max = 100) String barcode,
            @NotNull(message = "sellingPrice is required")
            @DecimalMin(value = "0.0", inclusive = true, message = "sellingPrice must not be negative")
            BigDecimal sellingPrice,
            @NotNull(message = "unitOfMeasureId is required") UUID unitOfMeasureId,
            @Valid TrackingConfigurationCommand trackingConfiguration,
            List<@Valid VariantAttributeInput> attributes
    ) {
    }

    record UpdateProductVariantCommand(
            @Size(max = 100) String sku,
            @Size(max = 200) String variantName,
            @Size(max = 100) String barcode,
            Boolean clearBarcode,
            @DecimalMin(value = "0.0", inclusive = true, message = "sellingPrice must not be negative")
            BigDecimal sellingPrice,
            UUID unitOfMeasureId,
            String status
    ) {
    }

    record CreateProductAttributeCommand(
            @NotBlank(message = "attributeName is required") @Size(max = 120) String attributeName,
            @NotBlank(message = "attributeType is required") String attributeType,
            @Size(max = 2000) String description
    ) {
    }

    record UpdateProductAttributeCommand(
            @Size(max = 120) String attributeName,
            String attributeType,
            @Size(max = 2000) String description,
            String status
    ) {
    }

    record UpsertVariantAttributeValueCommand(
            @NotBlank(message = "attributeValue is required") @Size(max = 255) String attributeValue
    ) {
    }

    record CreateProductImageCommand(
            @NotBlank(message = "imageUrl is required") @Size(max = 1000) String imageUrl,
            @NotBlank(message = "imageType is required") String imageType,
            @Size(max = 255) String altText,
            @Min(value = 0, message = "displayOrder must be >= 0") Integer displayOrder
    ) {
    }

    record UpdateProductImageCommand(
            @Size(max = 1000) String imageUrl,
            String imageType,
            @Size(max = 255) String altText,
            @Min(value = 0, message = "displayOrder must be >= 0") Integer displayOrder
    ) {
    }

    // Views
    record CategoryView(
            UUID id,
            UUID companyId,
            UUID parentCategoryId,
            String categoryName,
            String description,
            String status,
            Instant createdAt,
            Instant updatedAt
    ) {
    }

    record UnitOfMeasureView(
            UUID id,
            UUID companyId,
            String unitName,
            String unitSymbol,
            String description,
            String status,
            Instant createdAt
    ) {
    }

    record ProductView(
            UUID id,
            UUID companyId,
            UUID categoryId,
            String categoryName,
            String productName,
            String description,
            String brand,
            String status,
            Instant createdAt,
            Instant updatedAt
    ) {
    }

    record ProductDetailView(
            UUID id,
            UUID companyId,
            UUID categoryId,
            String categoryName,
            String productName,
            String description,
            String brand,
            String status,
            List<ProductVariantView> variants,
            List<ProductImageView> images,
            Instant createdAt,
            Instant updatedAt
    ) {
    }

    record TrackingConfigurationView(
            UUID id,
            UUID companyId,
            UUID productVariantId,
            boolean quantityTrackingEnabled,
            boolean serialTrackingEnabled,
            boolean batchTrackingEnabled,
            boolean expiryTrackingEnabled,
            Instant updatedAt
    ) {
    }

    record ProductAttributeView(
            UUID id,
            UUID companyId,
            String attributeName,
            String attributeType,
            String description,
            String status,
            Instant createdAt
    ) {
    }

    record VariantAttributeValueView(
            UUID id,
            UUID companyId,
            UUID productVariantId,
            UUID productAttributeId,
            String attributeName,
            String attributeType,
            String attributeValue
    ) {
    }

    record ProductVariantView(
            UUID id,
            UUID companyId,
            UUID productId,
            String productName,
            String sku,
            String variantName,
            String barcode,
            BigDecimal sellingPrice,
            String currency,
            UUID unitOfMeasureId,
            String unitSymbol,
            String status,
            TrackingConfigurationView trackingConfiguration,
            List<VariantAttributeValueView> attributes,
            Instant createdAt,
            Instant updatedAt
    ) {
    }

    record ProductImageView(
            UUID id,
            UUID companyId,
            UUID productId,
            String imageUrl,
            String imageType,
            String altText,
            int displayOrder,
            Instant createdAt
    ) {
    }
}

