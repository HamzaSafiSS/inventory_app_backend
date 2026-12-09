package com.company.inventory.catalog.infrastructure;

import com.company.inventory.catalog.application.CatalogService.CategoryView;
import com.company.inventory.catalog.application.CatalogService.ProductAttributeView;
import com.company.inventory.catalog.application.CatalogService.ProductImageView;
import com.company.inventory.catalog.application.CatalogService.ProductVariantView;
import com.company.inventory.catalog.application.CatalogService.ProductView;
import com.company.inventory.catalog.application.CatalogService.TrackingConfigurationView;
import com.company.inventory.catalog.application.CatalogService.UnitOfMeasureView;
import com.company.inventory.catalog.application.CatalogService.VariantAttributeValueView;
import com.company.inventory.catalog.domain.AttributeType;
import com.company.inventory.catalog.domain.CatalogStatus;
import com.company.inventory.catalog.domain.CategoryEntity;
import com.company.inventory.catalog.domain.ProductAttributeEntity;
import com.company.inventory.catalog.domain.ProductEntity;
import com.company.inventory.catalog.domain.ProductImageEntity;
import com.company.inventory.catalog.domain.ProductImageType;
import com.company.inventory.catalog.domain.ProductTrackingConfigurationEntity;
import com.company.inventory.catalog.domain.ProductVariantEntity;
import com.company.inventory.catalog.domain.UnitOfMeasureEntity;
import com.company.inventory.catalog.domain.VariantAttributeValueEntity;
import com.company.inventory.common.application.security.AuthenticatedPrincipal;
import com.company.inventory.common.exception.BadRequestException;
import com.company.inventory.common.exception.BusinessRuleException;
import com.company.inventory.common.exception.ForbiddenException;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.net.URI;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@Component
class CatalogSupportHelper {

    private final ProductAttributeRepository attributeRepository;
    private final VariantAttributeValueRepository attributeValueRepository;
    private final ProductTrackingConfigurationRepository trackingRepository;
    private final UnitOfMeasureRepository unitOfMeasureRepository;

    CatalogSupportHelper(
            ProductAttributeRepository attributeRepository,
            VariantAttributeValueRepository attributeValueRepository,
            ProductTrackingConfigurationRepository trackingRepository,
            UnitOfMeasureRepository unitOfMeasureRepository
    ) {
        this.attributeRepository = attributeRepository;
        this.attributeValueRepository = attributeValueRepository;
        this.trackingRepository = trackingRepository;
        this.unitOfMeasureRepository = unitOfMeasureRepository;
    }

    UUID requireCompanyId(AuthenticatedPrincipal principal) {
        if (principal == null || principal.activeCompanyId() == null) {
            throw new ForbiddenException("COMPANY_CONTEXT_REQUIRED", "An active company context is required");
        }
        return principal.activeCompanyId();
    }

    CatalogStatus parseStatus(String rawStatus) {
        if (rawStatus == null || rawStatus.isBlank()) {
            return null;
        }
        try {
            return CatalogStatus.valueOf(rawStatus.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException("INVALID_CATALOG_STATUS", "Invalid catalog status: " + rawStatus);
        }
    }

    CatalogStatus parseRequiredStatus(String rawStatus) {
        CatalogStatus parsed = parseStatus(rawStatus);
        if (parsed == null) {
            throw new BadRequestException("INVALID_CATALOG_STATUS", "Target catalog status is required");
        }
        return parsed;
    }

    AttributeType parseAttributeType(String rawType) {
        if (rawType == null || rawType.isBlank()) {
            return null;
        }
        try {
            return AttributeType.valueOf(rawType.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException("INVALID_ATTRIBUTE_TYPE", "Invalid attribute type: " + rawType);
        }
    }

    ProductImageType parseImageType(String rawType) {
        if (rawType == null || rawType.isBlank()) {
            return null;
        }
        try {
            return ProductImageType.valueOf(rawType.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException("INVALID_IMAGE_TYPE", "Invalid product image type: " + rawType);
        }
    }

    String validateImageUrl(String rawUrl) {
        if (rawUrl == null || rawUrl.isBlank()) {
            throw new BadRequestException("INVALID_IMAGE_URL", "Image URL must not be blank");
        }
        String url = rawUrl.trim();
        for (int i = 0; i < url.length(); i++) {
            if (Character.isWhitespace(url.charAt(i))) {
                throw new BadRequestException("INVALID_IMAGE_URL", "Image URL must not contain whitespace");
            }
        }
        if (url.startsWith("/") && !url.startsWith("//")) {
            return url;
        }
        try {
            URI uri = URI.create(url);
            String scheme = uri.getScheme() != null ? uri.getScheme().toLowerCase(Locale.ROOT) : "";
            if ((scheme.equals("https") || scheme.equals("http"))
                    && uri.getHost() != null && !uri.getHost().isBlank()) {
                return url;
            }
        } catch (IllegalArgumentException ignored) {
            // Fall through to BadRequestException
        }
        throw new BadRequestException(
                "INVALID_IMAGE_URL",
                "Image URL must be a valid http(s) URL or a relative asset path starting with '/'"
        );
    }

    String validateAttributeValue(AttributeType type, String rawValue) {
        if (rawValue == null || rawValue.isBlank()) {
            throw new BadRequestException("INVALID_ATTRIBUTE_VALUE", "Attribute value must not be blank");
        }
        String trimmed = rawValue.trim();
        switch (type) {
            case NUMBER -> {
                try {
                    new BigDecimal(trimmed);
                } catch (NumberFormatException ex) {
                    throw new BusinessRuleException(
                            "INVALID_ATTRIBUTE_VALUE_TYPE",
                            "Attribute requires a numeric value: " + trimmed
                    );
                }
            }
            case BOOLEAN -> {
                if (!trimmed.equalsIgnoreCase("true") && !trimmed.equalsIgnoreCase("false")) {
                    throw new BusinessRuleException(
                            "INVALID_ATTRIBUTE_VALUE_TYPE",
                            "Attribute requires a boolean value ('true' or 'false')"
                    );
                }
                return trimmed.toLowerCase(Locale.ROOT);
            }
            case TEXT, SELECT -> {
                // Non-blank validated above
            }
        }
        return trimmed;
    }

    String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    CategoryView toCategoryView(CategoryEntity entity) {
        return new CategoryView(
                entity.getId(),
                entity.getCompanyId(),
                entity.getParentCategoryId(),
                entity.getCategoryName(),
                entity.getDescription(),
                entity.getStatus().name(),
                entity.getCreatedAt(),
                entity.getUpdatedAt()
        );
    }

    UnitOfMeasureView toUnitView(UnitOfMeasureEntity entity) {
        return new UnitOfMeasureView(
                entity.getId(),
                entity.getCompanyId(),
                entity.getUnitName(),
                entity.getUnitSymbol(),
                entity.getDescription(),
                entity.getStatus().name(),
                entity.getCreatedAt()
        );
    }

    ProductView toProductView(ProductEntity entity, String categoryName) {
        return new ProductView(
                entity.getId(),
                entity.getCompanyId(),
                entity.getCategoryId(),
                categoryName,
                entity.getProductName(),
                entity.getDescription(),
                entity.getBrand(),
                entity.getStatus().name(),
                entity.getCreatedAt(),
                entity.getUpdatedAt()
        );
    }

    TrackingConfigurationView toTrackingView(ProductTrackingConfigurationEntity entity) {
        return new TrackingConfigurationView(
                entity.getId(),
                entity.getCompanyId(),
                entity.getProductVariantId(),
                entity.isQuantityTrackingEnabled(),
                entity.isSerialTrackingEnabled(),
                entity.isBatchTrackingEnabled(),
                entity.isExpiryTrackingEnabled(),
                entity.getUpdatedAt()
        );
    }

    ProductAttributeView toAttributeView(ProductAttributeEntity entity) {
        return new ProductAttributeView(
                entity.getId(),
                entity.getCompanyId(),
                entity.getAttributeName(),
                entity.getAttributeType().name(),
                entity.getDescription(),
                entity.getStatus().name(),
                entity.getCreatedAt()
        );
    }

    ProductImageView toImageView(ProductImageEntity entity) {
        return new ProductImageView(
                entity.getId(),
                entity.getCompanyId(),
                entity.getProductId(),
                entity.getImageUrl(),
                entity.getImageType().name(),
                entity.getAltText(),
                entity.getDisplayOrder(),
                entity.getCreatedAt()
        );
    }

    List<ProductVariantView> mapVariantViews(
            UUID companyId,
            List<ProductVariantEntity> variants,
            Map<UUID, ProductEntity> productsById
    ) {
        if (variants.isEmpty()) {
            return List.of();
        }
        Collection<UUID> variantIds = variants.stream().map(ProductVariantEntity::getId).toList();

        Map<UUID, ProductTrackingConfigurationEntity> trackingByVariant = new LinkedHashMap<>();
        for (ProductTrackingConfigurationEntity cfg : trackingRepository
                .findAllByCompanyIdAndProductVariantIdIn(companyId, variantIds)) {
            trackingByVariant.put(cfg.getProductVariantId(), cfg);
        }

        Map<UUID, ProductAttributeEntity> attributesById = new LinkedHashMap<>();
        for (ProductAttributeEntity attr : attributeRepository.findAllByCompanyIdOrderByAttributeNameAsc(companyId)) {
            attributesById.put(attr.getId(), attr);
        }

        Map<UUID, List<VariantAttributeValueView>> valuesByVariant = new LinkedHashMap<>();
        for (VariantAttributeValueEntity value : attributeValueRepository
                .findAllByCompanyIdAndProductVariantIdIn(companyId, variantIds)) {
            ProductAttributeEntity attr = attributesById.get(value.getProductAttributeId());
            if (attr == null) {
                continue;
            }
            valuesByVariant.computeIfAbsent(value.getProductVariantId(), ignored -> new java.util.ArrayList<>())
                    .add(new VariantAttributeValueView(
                            value.getId(),
                            value.getCompanyId(),
                            value.getProductVariantId(),
                            value.getProductAttributeId(),
                            attr.getAttributeName(),
                            attr.getAttributeType().name(),
                            value.getAttributeValue()
                    ));
        }

        Map<UUID, UnitOfMeasureEntity> unitsById = new LinkedHashMap<>();
        for (UnitOfMeasureEntity uom : unitOfMeasureRepository.findAllByCompanyIdOrderByUnitNameAsc(companyId)) {
            unitsById.put(uom.getId(), uom);
        }

        return variants.stream().map(variant -> {
            ProductEntity product = productsById.get(variant.getProductId());
            UnitOfMeasureEntity uom = unitsById.get(variant.getUnitOfMeasureId());
            ProductTrackingConfigurationEntity cfg = trackingByVariant.get(variant.getId());
            return new ProductVariantView(
                    variant.getId(),
                    variant.getCompanyId(),
                    variant.getProductId(),
                    product != null ? product.getProductName() : null,
                    variant.getSku(),
                    variant.getVariantName(),
                    variant.getBarcode(),
                    variant.getSellingPrice(),
                    variant.getCurrency(),
                    variant.getUnitOfMeasureId(),
                    uom != null ? uom.getUnitSymbol() : null,
                    variant.getStatus().name(),
                    cfg != null ? toTrackingView(cfg) : null,
                    List.copyOf(valuesByVariant.getOrDefault(variant.getId(), List.of())),
                    variant.getCreatedAt(),
                    variant.getUpdatedAt()
            );
        }).toList();
    }
}

