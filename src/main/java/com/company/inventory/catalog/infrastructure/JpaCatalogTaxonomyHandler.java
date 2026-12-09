package com.company.inventory.catalog.infrastructure;

import com.company.inventory.audit.application.AuditEventPublisher;
import com.company.inventory.audit.application.AuditEventRequest;
import com.company.inventory.catalog.application.CatalogService.CategoryView;
import com.company.inventory.catalog.application.CatalogService.CreateCategoryCommand;
import com.company.inventory.catalog.application.CatalogService.CreateProductAttributeCommand;
import com.company.inventory.catalog.application.CatalogService.CreateUnitOfMeasureCommand;
import com.company.inventory.catalog.application.CatalogService.ProductAttributeView;
import com.company.inventory.catalog.application.CatalogService.TrackingConfigurationCommand;
import com.company.inventory.catalog.application.CatalogService.TrackingConfigurationView;
import com.company.inventory.catalog.application.CatalogService.UnitOfMeasureView;
import com.company.inventory.catalog.application.CatalogService.UpdateCategoryCommand;
import com.company.inventory.catalog.application.CatalogService.UpdateProductAttributeCommand;
import com.company.inventory.catalog.application.CatalogService.UpdateUnitOfMeasureCommand;
import com.company.inventory.catalog.application.CatalogService.UpsertVariantAttributeValueCommand;
import com.company.inventory.catalog.application.CatalogService.VariantAttributeInput;
import com.company.inventory.catalog.application.CatalogService.VariantAttributeValueView;
import com.company.inventory.catalog.domain.AttributeType;
import com.company.inventory.catalog.domain.CatalogStatus;
import com.company.inventory.catalog.domain.CategoryEntity;
import com.company.inventory.catalog.domain.ProductAttributeEntity;
import com.company.inventory.catalog.domain.ProductTrackingConfigurationEntity;
import com.company.inventory.catalog.domain.ProductVariantEntity;
import com.company.inventory.catalog.domain.UnitOfMeasureEntity;
import com.company.inventory.catalog.domain.VariantAttributeValueEntity;
import com.company.inventory.common.application.security.AuthenticatedPrincipal;
import com.company.inventory.common.exception.BusinessRuleException;
import com.company.inventory.common.exception.ConflictException;
import com.company.inventory.common.exception.ResourceNotFoundException;
import org.springframework.stereotype.Component;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

@Component
class JpaCatalogTaxonomyHandler {

    private final CategoryRepository categoryRepository;
    private final UnitOfMeasureRepository unitOfMeasureRepository;
    private final ProductAttributeRepository attributeRepository;
    private final VariantAttributeValueRepository attributeValueRepository;
    private final ProductTrackingConfigurationRepository trackingRepository;
    private final ProductVariantRepository variantRepository;
    private final CatalogSupportHelper helper;
    private final AuditEventPublisher auditEventPublisher;

    JpaCatalogTaxonomyHandler(
            CategoryRepository categoryRepository,
            UnitOfMeasureRepository unitOfMeasureRepository,
            ProductAttributeRepository attributeRepository,
            VariantAttributeValueRepository attributeValueRepository,
            ProductTrackingConfigurationRepository trackingRepository,
            ProductVariantRepository variantRepository,
            CatalogSupportHelper helper,
            AuditEventPublisher auditEventPublisher
    ) {
        this.categoryRepository = categoryRepository;
        this.unitOfMeasureRepository = unitOfMeasureRepository;
        this.attributeRepository = attributeRepository;
        this.attributeValueRepository = attributeValueRepository;
        this.trackingRepository = trackingRepository;
        this.variantRepository = variantRepository;
        this.helper = helper;
        this.auditEventPublisher = auditEventPublisher;
    }

    List<CategoryView> listCategories(UUID companyId, String status, String search) {
        CatalogStatus parsedStatus = helper.parseStatus(status);
        String needle = helper.trimToNull(search);
        String lowerNeedle = needle != null ? needle.toLowerCase(Locale.ROOT) : null;
        return categoryRepository.findAllByCompanyIdOrderByCategoryNameAsc(companyId).stream()
                .filter(c -> parsedStatus == null || c.getStatus() == parsedStatus)
                .filter(c -> lowerNeedle == null || c.getCategoryName().toLowerCase(Locale.ROOT).contains(lowerNeedle))
                .map(helper::toCategoryView)
                .toList();
    }

    CategoryView createCategory(
            UUID companyId,
            AuthenticatedPrincipal principal,
            CreateCategoryCommand command,
            String ipAddress
    ) {
        UUID parentId = command.parentCategoryId();
        if (parentId != null) {
            CategoryEntity parent = requireCategory(companyId, parentId);
            if (parent.getStatus() != CatalogStatus.ACTIVE) {
                throw new BusinessRuleException("PARENT_CATEGORY_NOT_ACTIVE", "Parent category must be ACTIVE");
            }
        }
        String name = command.categoryName().trim();
        ensureUniqueCategoryName(companyId, parentId, name);

        CategoryEntity saved = categoryRepository.save(new CategoryEntity(
                companyId,
                parentId,
                name,
                helper.trimToNull(command.description())
        ));
        auditEventPublisher.record(AuditEventRequest.success(
                companyId,
                principal.principalId(),
                principal.actorType(),
                "CATEGORY_CREATED",
                "Category",
                saved.getId(),
                null,
                Map.of("categoryName", saved.getCategoryName()),
                ipAddress
        ));
        return helper.toCategoryView(saved);
    }

    CategoryView getCategory(UUID companyId, UUID categoryId) {
        return helper.toCategoryView(requireCategory(companyId, categoryId));
    }

    CategoryView updateCategory(
            UUID companyId,
            AuthenticatedPrincipal principal,
            UUID categoryId,
            UpdateCategoryCommand command,
            String ipAddress
    ) {
        CategoryEntity existing = requireCategory(companyId, categoryId);

        boolean clearParent = Boolean.TRUE.equals(command.clearParentCategory());
        boolean updateParent = clearParent || command.parentCategoryId() != null;
        UUID targetParentId = clearParent
                ? null
                : (command.parentCategoryId() != null ? command.parentCategoryId() : existing.getParentCategoryId());

        if (targetParentId != null) {
            validateNoCategoryCycle(companyId, categoryId, targetParentId);
            CategoryEntity parent = requireCategory(companyId, targetParentId);
            if (parent.getStatus() != CatalogStatus.ACTIVE) {
                throw new BusinessRuleException("PARENT_CATEGORY_NOT_ACTIVE", "Parent category must be ACTIVE");
            }
        }

        String targetName = command.categoryName() != null && !command.categoryName().isBlank()
                ? command.categoryName().trim()
                : existing.getCategoryName();

        boolean siblingIdentityChanged = !Objects.equals(targetParentId, existing.getParentCategoryId())
                || !targetName.equalsIgnoreCase(existing.getCategoryName());
        if (siblingIdentityChanged) {
            ensureUniqueCategoryName(companyId, targetParentId, targetName);
        }

        CatalogStatus targetStatus = helper.parseStatus(command.status());
        if (targetStatus == CatalogStatus.INACTIVE
                && existing.getStatus() != CatalogStatus.INACTIVE
                && categoryRepository.existsByCompanyIdAndParentCategoryIdAndStatus(
                        companyId, categoryId, CatalogStatus.ACTIVE)) {
            throw new BusinessRuleException(
                    "CATEGORY_HAS_ACTIVE_CHILDREN",
                    "Cannot deactivate category while active child categories exist"
            );
        }

        existing.update(targetParentId, updateParent, targetName, command.description(), targetStatus);
        CategoryEntity saved = categoryRepository.save(existing);

        auditEventPublisher.record(AuditEventRequest.success(
                companyId,
                principal.principalId(),
                principal.actorType(),
                "CATEGORY_UPDATED",
                "Category",
                saved.getId(),
                null,
                Map.of("categoryName", saved.getCategoryName(), "status", saved.getStatus().name()),
                ipAddress
        ));
        return helper.toCategoryView(saved);
    }

    List<UnitOfMeasureView> listUnitsOfMeasure(UUID companyId, String status, String search) {
        CatalogStatus parsedStatus = helper.parseStatus(status);
        String needle = helper.trimToNull(search);
        String lowerNeedle = needle != null ? needle.toLowerCase(Locale.ROOT) : null;
        return unitOfMeasureRepository.findAllByCompanyIdOrderByUnitNameAsc(companyId).stream()
                .filter(u -> parsedStatus == null || u.getStatus() == parsedStatus)
                .filter(u -> lowerNeedle == null
                        || u.getUnitName().toLowerCase(Locale.ROOT).contains(lowerNeedle)
                        || u.getUnitSymbol().toLowerCase(Locale.ROOT).contains(lowerNeedle))
                .map(helper::toUnitView)
                .toList();
    }

    UnitOfMeasureView createUnitOfMeasure(
            UUID companyId,
            AuthenticatedPrincipal principal,
            CreateUnitOfMeasureCommand command,
            String ipAddress
    ) {
        String name = command.unitName().trim();
        String symbol = command.unitSymbol().trim();
        if (unitOfMeasureRepository.existsByCompanyIdAndUnitNameIgnoreCase(companyId, name)) {
            throw new ConflictException("DUPLICATE_UNIT_NAME", "Unit name already exists: " + name);
        }
        if (unitOfMeasureRepository.existsByCompanyIdAndUnitSymbolIgnoreCase(companyId, symbol)) {
            throw new ConflictException("DUPLICATE_UNIT_SYMBOL", "Unit symbol already exists: " + symbol);
        }

        UnitOfMeasureEntity saved = unitOfMeasureRepository.save(new UnitOfMeasureEntity(
                companyId,
                name,
                symbol,
                helper.trimToNull(command.description())
        ));
        auditEventPublisher.record(AuditEventRequest.success(
                companyId,
                principal.principalId(),
                principal.actorType(),
                "UNIT_OF_MEASURE_CREATED",
                "UnitOfMeasure",
                saved.getId(),
                null,
                Map.of("unitName", saved.getUnitName(), "unitSymbol", saved.getUnitSymbol()),
                ipAddress
        ));
        return helper.toUnitView(saved);
    }

    UnitOfMeasureView getUnitOfMeasure(UUID companyId, UUID unitId) {
        return helper.toUnitView(requireUnitOfMeasure(companyId, unitId));
    }

    UnitOfMeasureView updateUnitOfMeasure(
            UUID companyId,
            AuthenticatedPrincipal principal,
            UUID unitId,
            UpdateUnitOfMeasureCommand command,
            String ipAddress
    ) {
        UnitOfMeasureEntity existing = requireUnitOfMeasure(companyId, unitId);
        if (command.unitName() != null && !command.unitName().isBlank()) {
            String trimmedName = command.unitName().trim();
            if (!trimmedName.equalsIgnoreCase(existing.getUnitName())
                    && unitOfMeasureRepository.existsByCompanyIdAndUnitNameIgnoreCase(companyId, trimmedName)) {
                throw new ConflictException("DUPLICATE_UNIT_NAME", "Unit name already exists: " + trimmedName);
            }
        }
        if (command.unitSymbol() != null && !command.unitSymbol().isBlank()) {
            String trimmedSymbol = command.unitSymbol().trim();
            if (!trimmedSymbol.equalsIgnoreCase(existing.getUnitSymbol())
                    && unitOfMeasureRepository.existsByCompanyIdAndUnitSymbolIgnoreCase(companyId, trimmedSymbol)) {
                throw new ConflictException("DUPLICATE_UNIT_SYMBOL", "Unit symbol already exists: " + trimmedSymbol);
            }
        }
        CatalogStatus targetStatus = helper.parseStatus(command.status());
        existing.update(command.unitName(), command.unitSymbol(), command.description(), targetStatus);
        UnitOfMeasureEntity saved = unitOfMeasureRepository.save(existing);

        auditEventPublisher.record(AuditEventRequest.success(
                companyId,
                principal.principalId(),
                principal.actorType(),
                "UNIT_OF_MEASURE_UPDATED",
                "UnitOfMeasure",
                saved.getId(),
                null,
                Map.of("unitSymbol", saved.getUnitSymbol(), "status", saved.getStatus().name()),
                ipAddress
        ));
        return helper.toUnitView(saved);
    }

    List<ProductAttributeView> listAttributes(UUID companyId, String status) {
        CatalogStatus parsedStatus = helper.parseStatus(status);
        return attributeRepository.findAllByCompanyIdOrderByAttributeNameAsc(companyId).stream()
                .filter(a -> parsedStatus == null || a.getStatus() == parsedStatus)
                .map(helper::toAttributeView)
                .toList();
    }

    ProductAttributeView createAttribute(
            UUID companyId,
            AuthenticatedPrincipal principal,
            CreateProductAttributeCommand command,
            String ipAddress
    ) {
        String name = command.attributeName().trim();
        if (attributeRepository.existsByCompanyIdAndAttributeNameIgnoreCase(companyId, name)) {
            throw new ConflictException("DUPLICATE_ATTRIBUTE_NAME", "Product attribute already exists: " + name);
        }
        AttributeType type = helper.parseAttributeType(command.attributeType());

        ProductAttributeEntity saved = attributeRepository.save(new ProductAttributeEntity(
                companyId,
                name,
                type,
                helper.trimToNull(command.description())
        ));
        auditEventPublisher.record(AuditEventRequest.success(
                companyId,
                principal.principalId(),
                principal.actorType(),
                "PRODUCT_ATTRIBUTE_CREATED",
                "ProductAttribute",
                saved.getId(),
                null,
                Map.of("attributeName", saved.getAttributeName(), "attributeType", saved.getAttributeType().name()),
                ipAddress
        ));
        return helper.toAttributeView(saved);
    }

    ProductAttributeView updateAttribute(
            UUID companyId,
            AuthenticatedPrincipal principal,
            UUID attributeId,
            UpdateProductAttributeCommand command,
            String ipAddress
    ) {
        ProductAttributeEntity existing = requireAttribute(companyId, attributeId);
        if (command.attributeName() != null && !command.attributeName().isBlank()) {
            String trimmedName = command.attributeName().trim();
            if (!trimmedName.equalsIgnoreCase(existing.getAttributeName())
                    && attributeRepository.existsByCompanyIdAndAttributeNameIgnoreCase(companyId, trimmedName)) {
                throw new ConflictException(
                        "DUPLICATE_ATTRIBUTE_NAME",
                        "Product attribute already exists: " + trimmedName
                );
            }
        }
        AttributeType type = helper.parseAttributeType(command.attributeType());
        CatalogStatus status = helper.parseStatus(command.status());
        existing.update(command.attributeName(), type, command.description(), status);
        ProductAttributeEntity saved = attributeRepository.save(existing);

        auditEventPublisher.record(AuditEventRequest.success(
                companyId,
                principal.principalId(),
                principal.actorType(),
                "PRODUCT_ATTRIBUTE_UPDATED",
                "ProductAttribute",
                saved.getId(),
                null,
                Map.of("attributeName", saved.getAttributeName(), "status", saved.getStatus().name()),
                ipAddress
        ));
        return helper.toAttributeView(saved);
    }

    TrackingConfigurationView getTrackingConfiguration(UUID companyId, UUID variantId) {
        requireVariant(companyId, variantId);
        ProductTrackingConfigurationEntity cfg = trackingRepository
                .findByCompanyIdAndProductVariantId(companyId, variantId)
                .orElseThrow(() -> new ResourceNotFoundException("ProductTrackingConfiguration", variantId));
        return helper.toTrackingView(cfg);
    }

    TrackingConfigurationView updateTrackingConfiguration(
            UUID companyId,
            AuthenticatedPrincipal principal,
            UUID variantId,
            TrackingConfigurationCommand command,
            String ipAddress
    ) {
        requireVariant(companyId, variantId);
        ProductTrackingConfigurationEntity existing = trackingRepository
                .findByCompanyIdAndProductVariantId(companyId, variantId)
                .orElse(null);

        Map<String, Object> before = existing == null ? null : snapshotTracking(existing);
        ProductTrackingConfigurationEntity saved;
        if (existing != null) {
            existing.updateTracking(
                    command.quantityTrackingEnabled(),
                    command.serialTrackingEnabled(),
                    command.batchTrackingEnabled(),
                    command.expiryTrackingEnabled()
            );
            saved = trackingRepository.save(existing);
        } else {
            saved = trackingRepository.save(new ProductTrackingConfigurationEntity(
                    companyId,
                    variantId,
                    command.quantityTrackingEnabled(),
                    command.serialTrackingEnabled(),
                    command.batchTrackingEnabled(),
                    command.expiryTrackingEnabled()
            ));
        }

        auditEventPublisher.record(AuditEventRequest.success(
                companyId,
                principal.principalId(),
                principal.actorType(),
                "TRACKING_CONFIGURATION_UPDATED",
                "ProductTrackingConfiguration",
                saved.getId(),
                before,
                snapshotTracking(saved),
                ipAddress
        ));
        return helper.toTrackingView(saved);
    }

    void saveInitialVariantAttributes(UUID companyId, UUID variantId, List<VariantAttributeInput> inputs) {
        if (inputs == null || inputs.isEmpty()) {
            return;
        }
        Map<UUID, String> deduplicated = new LinkedHashMap<>();
        for (VariantAttributeInput input : inputs) {
            deduplicated.put(input.productAttributeId(), input.attributeValue());
        }
        for (Map.Entry<UUID, String> entry : deduplicated.entrySet()) {
            ProductAttributeEntity attr = requireActiveAttribute(companyId, entry.getKey());
            String normalizedValue = helper.validateAttributeValue(attr.getAttributeType(), entry.getValue());
            attributeValueRepository.save(new VariantAttributeValueEntity(
                    companyId,
                    variantId,
                    attr.getId(),
                    normalizedValue
            ));
        }
    }

    List<VariantAttributeValueView> listVariantAttributeValues(UUID companyId, UUID variantId) {
        requireVariant(companyId, variantId);
        Map<UUID, ProductAttributeEntity> attrsById = new LinkedHashMap<>();
        for (ProductAttributeEntity attr : attributeRepository.findAllByCompanyIdOrderByAttributeNameAsc(companyId)) {
            attrsById.put(attr.getId(), attr);
        }
        return attributeValueRepository.findAllByCompanyIdAndProductVariantId(companyId, variantId).stream()
                .map(val -> {
                    ProductAttributeEntity attr = attrsById.get(val.getProductAttributeId());
                    return new VariantAttributeValueView(
                            val.getId(),
                            val.getCompanyId(),
                            val.getProductVariantId(),
                            val.getProductAttributeId(),
                            attr != null ? attr.getAttributeName() : null,
                            attr != null ? attr.getAttributeType().name() : null,
                            val.getAttributeValue()
                    );
                })
                .toList();
    }

    VariantAttributeValueView upsertVariantAttributeValue(
            UUID companyId,
            AuthenticatedPrincipal principal,
            UUID variantId,
            UUID attributeId,
            UpsertVariantAttributeValueCommand command,
            String ipAddress
    ) {
        requireVariant(companyId, variantId);
        ProductAttributeEntity attr = requireActiveAttribute(companyId, attributeId);
        String validatedValue = helper.validateAttributeValue(attr.getAttributeType(), command.attributeValue());

        VariantAttributeValueEntity existing = attributeValueRepository
                .findByCompanyIdAndProductVariantIdAndProductAttributeId(companyId, variantId, attributeId)
                .orElse(null);

        VariantAttributeValueEntity saved;
        if (existing != null) {
            existing.updateValue(validatedValue);
            saved = attributeValueRepository.save(existing);
        } else {
            saved = attributeValueRepository.save(new VariantAttributeValueEntity(
                    companyId,
                    variantId,
                    attributeId,
                    validatedValue
            ));
        }

        auditEventPublisher.record(AuditEventRequest.success(
                companyId,
                principal.principalId(),
                principal.actorType(),
                "VARIANT_ATTRIBUTE_UPSERTED",
                "VariantAttributeValue",
                saved.getId(),
                null,
                Map.of("variantId", variantId, "attributeName", attr.getAttributeName(), "value", saved.getAttributeValue()),
                ipAddress
        ));
        return new VariantAttributeValueView(
                saved.getId(),
                saved.getCompanyId(),
                saved.getProductVariantId(),
                saved.getProductAttributeId(),
                attr.getAttributeName(),
                attr.getAttributeType().name(),
                saved.getAttributeValue()
        );
    }

    void removeVariantAttributeValue(
            UUID companyId,
            AuthenticatedPrincipal principal,
            UUID variantId,
            UUID attributeId,
            String ipAddress
    ) {
        requireVariant(companyId, variantId);
        VariantAttributeValueEntity existing = attributeValueRepository
                .findByCompanyIdAndProductVariantIdAndProductAttributeId(companyId, variantId, attributeId)
                .orElseThrow(() -> new ResourceNotFoundException("VariantAttributeValue", attributeId));
        attributeValueRepository.delete(existing);

        auditEventPublisher.record(AuditEventRequest.success(
                companyId,
                principal.principalId(),
                principal.actorType(),
                "VARIANT_ATTRIBUTE_REMOVED",
                "VariantAttributeValue",
                existing.getId(),
                Map.of("variantId", variantId, "attributeId", attributeId),
                null,
                ipAddress
        ));
    }

    CategoryEntity requireCategory(UUID companyId, UUID categoryId) {
        return categoryRepository.findByIdAndCompanyId(categoryId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Category", categoryId));
    }

    UnitOfMeasureEntity requireUnitOfMeasure(UUID companyId, UUID unitId) {
        return unitOfMeasureRepository.findByIdAndCompanyId(unitId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("UnitOfMeasure", unitId));
    }

    UnitOfMeasureEntity requireActiveUnitOfMeasure(UUID companyId, UUID unitId) {
        UnitOfMeasureEntity unit = requireUnitOfMeasure(companyId, unitId);
        if (unit.getStatus() != CatalogStatus.ACTIVE) {
            throw new BusinessRuleException("UNIT_OF_MEASURE_NOT_ACTIVE", "Unit of measure must be ACTIVE");
        }
        return unit;
    }

    private ProductAttributeEntity requireAttribute(UUID companyId, UUID attributeId) {
        return attributeRepository.findByIdAndCompanyId(attributeId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("ProductAttribute", attributeId));
    }

    private ProductAttributeEntity requireActiveAttribute(UUID companyId, UUID attributeId) {
        ProductAttributeEntity attr = requireAttribute(companyId, attributeId);
        if (attr.getStatus() != CatalogStatus.ACTIVE) {
            throw new BusinessRuleException("ATTRIBUTE_NOT_ACTIVE", "Product attribute must be ACTIVE");
        }
        return attr;
    }

    private ProductVariantEntity requireVariant(UUID companyId, UUID variantId) {
        return variantRepository.findByIdAndCompanyId(variantId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("ProductVariant", variantId));
    }

    private void ensureUniqueCategoryName(UUID companyId, UUID parentId, String categoryName) {
        boolean duplicate = parentId == null
                ? categoryRepository.existsByCompanyIdAndParentCategoryIdIsNullAndCategoryNameIgnoreCase(
                        companyId, categoryName)
                : categoryRepository.existsByCompanyIdAndParentCategoryIdAndCategoryNameIgnoreCase(
                        companyId, parentId, categoryName);
        if (duplicate) {
            throw new ConflictException(
                    "DUPLICATE_CATEGORY_NAME",
                    "Category name already exists under the selected parent category: " + categoryName
            );
        }
    }

    private void validateNoCategoryCycle(UUID companyId, UUID categoryId, UUID targetParentId) {
        if (categoryId.equals(targetParentId)) {
            throw new BusinessRuleException("CATEGORY_CYCLE_DETECTED", "A category cannot be its own parent");
        }
        Set<UUID> visited = new HashSet<>();
        UUID current = targetParentId;
        while (current != null) {
            if (current.equals(categoryId) || !visited.add(current)) {
                throw new BusinessRuleException(
                        "CATEGORY_CYCLE_DETECTED",
                        "Category parent assignment would create a circular hierarchy"
                );
            }
            CategoryEntity node = requireCategory(companyId, current);
            current = node.getParentCategoryId();
        }
    }

    private Map<String, Object> snapshotTracking(ProductTrackingConfigurationEntity entity) {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("quantityTrackingEnabled", entity.isQuantityTrackingEnabled());
        snapshot.put("serialTrackingEnabled", entity.isSerialTrackingEnabled());
        snapshot.put("batchTrackingEnabled", entity.isBatchTrackingEnabled());
        snapshot.put("expiryTrackingEnabled", entity.isExpiryTrackingEnabled());
        return snapshot;
    }
}

