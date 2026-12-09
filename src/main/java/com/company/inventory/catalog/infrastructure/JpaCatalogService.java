package com.company.inventory.catalog.infrastructure;

import com.company.inventory.audit.application.AuditEventPublisher;
import com.company.inventory.audit.application.AuditEventRequest;
import com.company.inventory.catalog.application.CatalogService;
import com.company.inventory.catalog.application.ProductFilterCriteria;
import com.company.inventory.catalog.application.VariantFilterCriteria;
import com.company.inventory.catalog.domain.CatalogStatus;
import com.company.inventory.catalog.domain.CategoryEntity;
import com.company.inventory.catalog.domain.ProductEntity;
import com.company.inventory.catalog.domain.ProductImageEntity;
import com.company.inventory.catalog.domain.ProductImageType;
import com.company.inventory.catalog.domain.ProductTrackingConfigurationEntity;
import com.company.inventory.catalog.domain.ProductVariantEntity;
import com.company.inventory.catalog.domain.UnitOfMeasureEntity;
import com.company.inventory.common.api.PagedResponse;
import com.company.inventory.common.application.security.AuthenticatedPrincipal;
import com.company.inventory.common.exception.BusinessRuleException;
import com.company.inventory.common.exception.ConflictException;
import com.company.inventory.common.exception.ResourceNotFoundException;
import com.company.inventory.tenant.application.CompanyManagementPort;
import com.company.inventory.tenant.application.CompanyView;
import com.company.inventory.tenant.application.TenantContextPort;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
class JpaCatalogService implements CatalogService {

    private final ProductRepository productRepository;
    private final ProductVariantRepository variantRepository;
    private final ProductTrackingConfigurationRepository trackingRepository;
    private final ProductImageRepository imageRepository;
    private final JpaCatalogTaxonomyHandler taxonomy;
    private final CatalogSupportHelper helper;
    private final CompanyManagementPort companyManagementPort;
    private final TenantContextPort tenantContextPort;
    private final AuditEventPublisher auditEventPublisher;

    JpaCatalogService(
            ProductRepository productRepository,
            ProductVariantRepository variantRepository,
            ProductTrackingConfigurationRepository trackingRepository,
            ProductImageRepository imageRepository,
            JpaCatalogTaxonomyHandler taxonomy,
            CatalogSupportHelper helper,
            CompanyManagementPort companyManagementPort,
            TenantContextPort tenantContextPort,
            AuditEventPublisher auditEventPublisher
    ) {
        this.productRepository = productRepository;
        this.variantRepository = variantRepository;
        this.trackingRepository = trackingRepository;
        this.imageRepository = imageRepository;
        this.taxonomy = taxonomy;
        this.helper = helper;
        this.companyManagementPort = companyManagementPort;
        this.tenantContextPort = tenantContextPort;
        this.auditEventPublisher = auditEventPublisher;
    }

    // Categories
    @Override
    @Transactional(readOnly = true)
    public List<CategoryView> listCategories(AuthenticatedPrincipal principal, String status, String search) {
        UUID companyId = prepareTenantContext(principal);
        return taxonomy.listCategories(companyId, status, search);
    }

    @Override
    @Transactional
    public CategoryView createCategory(
            AuthenticatedPrincipal principal,
            CreateCategoryCommand command,
            String ipAddress
    ) {
        UUID companyId = prepareActiveTenantForMutation(principal);
        return taxonomy.createCategory(companyId, principal, command, ipAddress);
    }

    @Override
    @Transactional(readOnly = true)
    public CategoryView getCategory(AuthenticatedPrincipal principal, UUID categoryId) {
        UUID companyId = prepareTenantContext(principal);
        return taxonomy.getCategory(companyId, categoryId);
    }

    @Override
    @Transactional
    public CategoryView updateCategory(
            AuthenticatedPrincipal principal,
            UUID categoryId,
            UpdateCategoryCommand command,
            String ipAddress
    ) {
        UUID companyId = prepareActiveTenantForMutation(principal);
        return taxonomy.updateCategory(companyId, principal, categoryId, command, ipAddress);
    }

    // Units of measure
    @Override
    @Transactional(readOnly = true)
    public List<UnitOfMeasureView> listUnitsOfMeasure(
            AuthenticatedPrincipal principal,
            String status,
            String search
    ) {
        UUID companyId = prepareTenantContext(principal);
        return taxonomy.listUnitsOfMeasure(companyId, status, search);
    }

    @Override
    @Transactional
    public UnitOfMeasureView createUnitOfMeasure(
            AuthenticatedPrincipal principal,
            CreateUnitOfMeasureCommand command,
            String ipAddress
    ) {
        UUID companyId = prepareActiveTenantForMutation(principal);
        return taxonomy.createUnitOfMeasure(companyId, principal, command, ipAddress);
    }

    @Override
    @Transactional(readOnly = true)
    public UnitOfMeasureView getUnitOfMeasure(AuthenticatedPrincipal principal, UUID unitId) {
        UUID companyId = prepareTenantContext(principal);
        return taxonomy.getUnitOfMeasure(companyId, unitId);
    }

    @Override
    @Transactional
    public UnitOfMeasureView updateUnitOfMeasure(
            AuthenticatedPrincipal principal,
            UUID unitId,
            UpdateUnitOfMeasureCommand command,
            String ipAddress
    ) {
        UUID companyId = prepareActiveTenantForMutation(principal);
        return taxonomy.updateUnitOfMeasure(companyId, principal, unitId, command, ipAddress);
    }

    // Products
    @Override
    @Transactional(readOnly = true)
    public PagedResponse<ProductView> listProducts(
            AuthenticatedPrincipal principal,
            ProductFilterCriteria criteria,
            Pageable pageable
    ) {
        UUID companyId = prepareTenantContext(principal);
        criteria.validateDateRange();

        Specification<ProductEntity> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("companyId"), companyId));
            if (criteria.getCategoryId() != null) {
                predicates.add(cb.equal(root.get("categoryId"), criteria.getCategoryId()));
            }
            CatalogStatus status = helper.parseStatus(criteria.getStatus());
            if (status != null) {
                predicates.add(cb.equal(root.get("status"), status));
            }
            String brand = helper.trimToNull(criteria.getBrand());
            if (brand != null) {
                predicates.add(cb.like(cb.lower(root.get("brand")), "%" + brand.toLowerCase(Locale.ROOT) + "%"));
            }
            String search = criteria.normalizedSearch();
            if (search != null) {
                String pattern = "%" + search.toLowerCase(Locale.ROOT) + "%";
                predicates.add(cb.or(
                        cb.like(cb.lower(root.get("productName")), pattern),
                        cb.like(cb.lower(cb.coalesce(root.get("brand"), "")), pattern),
                        cb.like(cb.lower(cb.coalesce(root.get("description"), "")), pattern)
                ));
            }
            if (criteria.getFromDate() != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("createdAt"), criteria.getFromDate()));
            }
            if (criteria.getToDate() != null) {
                predicates.add(cb.lessThanOrEqualTo(root.get("createdAt"), criteria.getToDate()));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };

        Page<ProductEntity> page = productRepository.findAll(spec, pageable);
        Map<UUID, String> categoryNames = taxonomy.listCategories(companyId, null, null).stream()
                .collect(Collectors.toMap(CategoryView::id, CategoryView::categoryName));

        Page<ProductView> mapped = page.map(p -> helper.toProductView(p, categoryNames.get(p.getCategoryId())));
        return PagedResponse.from(mapped);
    }

    @Override
    @Transactional
    public ProductView createProduct(
            AuthenticatedPrincipal principal,
            CreateProductCommand command,
            String ipAddress
    ) {
        UUID companyId = prepareActiveTenantForMutation(principal);
        CategoryEntity category = taxonomy.requireCategory(companyId, command.categoryId());
        if (category.getStatus() != CatalogStatus.ACTIVE) {
            throw new BusinessRuleException("CATEGORY_NOT_ACTIVE", "Category must be ACTIVE when creating a product");
        }

        ProductEntity saved = productRepository.save(new ProductEntity(
                companyId,
                category.getId(),
                command.productName().trim(),
                helper.trimToNull(command.description()),
                helper.trimToNull(command.brand())
        ));
        auditEventPublisher.record(AuditEventRequest.success(
                companyId,
                principal.principalId(),
                principal.actorType(),
                "PRODUCT_CREATED",
                "Product",
                saved.getId(),
                null,
                Map.of("productName", saved.getProductName(), "categoryId", saved.getCategoryId()),
                ipAddress
        ));
        return helper.toProductView(saved, category.getCategoryName());
    }

    @Override
    @Transactional(readOnly = true)
    public ProductDetailView getProduct(AuthenticatedPrincipal principal, UUID productId) {
        UUID companyId = prepareTenantContext(principal);
        ProductEntity product = requireProduct(companyId, productId);
        CategoryEntity category = taxonomy.requireCategory(companyId, product.getCategoryId());
        List<ProductVariantEntity> variants = variantRepository
                .findAllByCompanyIdAndProductIdOrderBySkuAsc(companyId, productId);
        List<ProductVariantView> variantViews = helper.mapVariantViews(
                companyId,
                variants,
                Map.of(product.getId(), product)
        );
        List<ProductImageView> images = imageRepository
                .findAllByCompanyIdAndProductIdOrderByDisplayOrderAscCreatedAtAsc(companyId, productId)
                .stream()
                .map(helper::toImageView)
                .toList();

        return new ProductDetailView(
                product.getId(),
                product.getCompanyId(),
                product.getCategoryId(),
                category.getCategoryName(),
                product.getProductName(),
                product.getDescription(),
                product.getBrand(),
                product.getStatus().name(),
                variantViews,
                images,
                product.getCreatedAt(),
                product.getUpdatedAt()
        );
    }

    @Override
    @Transactional
    public ProductView updateProduct(
            AuthenticatedPrincipal principal,
            UUID productId,
            UpdateProductCommand command,
            String ipAddress
    ) {
        UUID companyId = prepareActiveTenantForMutation(principal);
        ProductEntity product = requireProduct(companyId, productId);

        UUID targetCategoryId = command.categoryId() != null ? command.categoryId() : product.getCategoryId();
        CategoryEntity category = taxonomy.requireCategory(companyId, targetCategoryId);
        CatalogStatus targetStatus = helper.parseStatus(command.status());
        if ((command.categoryId() != null || targetStatus == CatalogStatus.ACTIVE)
                && category.getStatus() != CatalogStatus.ACTIVE) {
            throw new BusinessRuleException("CATEGORY_NOT_ACTIVE", "Category must be ACTIVE");
        }

        product.update(
                command.categoryId(),
                command.productName(),
                command.description(),
                command.brand(),
                targetStatus
        );
        ProductEntity saved = productRepository.save(product);

        auditEventPublisher.record(AuditEventRequest.success(
                companyId,
                principal.principalId(),
                principal.actorType(),
                "PRODUCT_UPDATED",
                "Product",
                saved.getId(),
                null,
                Map.of("productName", saved.getProductName(), "status", saved.getStatus().name()),
                ipAddress
        ));
        return helper.toProductView(saved, category.getCategoryName());
    }

    @Override
    @Transactional
    public ProductView updateProductStatus(
            AuthenticatedPrincipal principal,
            UUID productId,
            String targetStatus,
            String ipAddress
    ) {
        CatalogStatus parsed = helper.parseRequiredStatus(targetStatus);
        return updateProduct(
                principal,
                productId,
                new UpdateProductCommand(null, null, null, null, parsed.name()),
                ipAddress
        );
    }

    // Variants
    @Override
    @Transactional(readOnly = true)
    public PagedResponse<ProductVariantView> listVariants(
            AuthenticatedPrincipal principal,
            VariantFilterCriteria criteria,
            Pageable pageable
    ) {
        UUID companyId = prepareTenantContext(principal);
        criteria.validateDateRange();

        Specification<ProductVariantEntity> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("companyId"), companyId));
            if (criteria.getProductId() != null) {
                predicates.add(cb.equal(root.get("productId"), criteria.getProductId()));
            }
            if (criteria.getCategoryId() != null && query != null) {
                Subquery<UUID> productSubquery = query.subquery(UUID.class);
                Root<ProductEntity> productRoot = productSubquery.from(ProductEntity.class);
                productSubquery.select(productRoot.get("id")).where(
                        cb.equal(productRoot.get("companyId"), companyId),
                        cb.equal(productRoot.get("categoryId"), criteria.getCategoryId())
                );
                predicates.add(root.get("productId").in(productSubquery));
            }
            CatalogStatus status = helper.parseStatus(criteria.getStatus());
            if (status != null) {
                predicates.add(cb.equal(root.get("status"), status));
            }
            String skuFilter = helper.trimToNull(criteria.getSku());
            if (skuFilter != null) {
                predicates.add(cb.equal(cb.lower(root.get("sku")), skuFilter.toLowerCase(Locale.ROOT)));
            }
            String search = criteria.normalizedSearch();
            if (search != null) {
                String pattern = "%" + search.toLowerCase(Locale.ROOT) + "%";
                predicates.add(cb.or(
                        cb.like(cb.lower(root.get("sku")), pattern),
                        cb.like(cb.lower(root.get("variantName")), pattern),
                        cb.like(cb.lower(cb.coalesce(root.get("barcode"), "")), pattern)
                ));
            }
            if (criteria.getFromDate() != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("createdAt"), criteria.getFromDate()));
            }
            if (criteria.getToDate() != null) {
                predicates.add(cb.lessThanOrEqualTo(root.get("createdAt"), criteria.getToDate()));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };

        Page<ProductVariantEntity> page = variantRepository.findAll(spec, pageable);
        List<ProductVariantEntity> items = page.getContent();
        Set<UUID> productIds = items.stream().map(ProductVariantEntity::getProductId).collect(Collectors.toSet());
        Map<UUID, ProductEntity> productsById = productIds.isEmpty()
                ? Map.of()
                : productRepository.findAllByCompanyIdAndIdIn(companyId, productIds).stream()
                        .collect(Collectors.toMap(ProductEntity::getId, p -> p));
        Map<UUID, ProductVariantView> viewById = helper.mapVariantViews(companyId, items, productsById).stream()
                .collect(Collectors.toMap(ProductVariantView::id, v -> v));

        return PagedResponse.from(page.map(v -> viewById.get(v.getId())));
    }

    @Override
    @Transactional(readOnly = true)
    public List<ProductVariantView> listProductVariants(AuthenticatedPrincipal principal, UUID productId) {
        UUID companyId = prepareTenantContext(principal);
        ProductEntity product = requireProduct(companyId, productId);
        List<ProductVariantEntity> variants = variantRepository
                .findAllByCompanyIdAndProductIdOrderBySkuAsc(companyId, productId);
        return helper.mapVariantViews(companyId, variants, Map.of(product.getId(), product));
    }

    @Override
    @Transactional
    public ProductVariantView createVariant(
            AuthenticatedPrincipal principal,
            UUID productId,
            CreateProductVariantCommand command,
            String ipAddress
    ) {
        UUID companyId = prepareActiveTenantForMutation(principal);
        CompanyView company = companyManagementPort.requireActiveCompany(companyId);
        ProductEntity product = requireProduct(companyId, productId);
        if (product.getStatus() != CatalogStatus.ACTIVE) {
            throw new BusinessRuleException(
                    "PRODUCT_NOT_ACTIVE",
                    "Cannot create a variant under an inactive product"
            );
        }

        UnitOfMeasureEntity uom = taxonomy.requireActiveUnitOfMeasure(companyId, command.unitOfMeasureId());
        String sku = command.sku().trim();
        if (variantRepository.existsByCompanyIdAndSkuIgnoreCase(companyId, sku)) {
            throw new ConflictException("DUPLICATE_SKU", "SKU already exists in this company: " + sku);
        }
        String barcode = helper.trimToNull(command.barcode());
        if (barcode != null && variantRepository.existsByCompanyIdAndBarcodeIgnoreCase(companyId, barcode)) {
            throw new ConflictException("DUPLICATE_BARCODE", "Barcode already exists in this company: " + barcode);
        }

        boolean qtyTracking = command.trackingConfiguration() == null
                || command.trackingConfiguration().quantityTrackingEnabled();
        boolean serialTracking = command.trackingConfiguration() != null
                && command.trackingConfiguration().serialTrackingEnabled();
        boolean batchTracking = command.trackingConfiguration() != null
                && command.trackingConfiguration().batchTrackingEnabled();
        boolean expiryTracking = command.trackingConfiguration() != null
                && command.trackingConfiguration().expiryTrackingEnabled();
        ProductTrackingConfigurationEntity.validateCompatibility(
                qtyTracking,
                serialTracking,
                batchTracking,
                expiryTracking
        );

        ProductVariantEntity saved = variantRepository.save(new ProductVariantEntity(
                companyId,
                product.getId(),
                sku,
                command.variantName().trim(),
                barcode,
                command.sellingPrice(),
                company.defaultCurrency(),
                uom.getId()
        ));

        trackingRepository.save(new ProductTrackingConfigurationEntity(
                companyId,
                saved.getId(),
                qtyTracking,
                serialTracking,
                batchTracking,
                expiryTracking
        ));
        taxonomy.saveInitialVariantAttributes(companyId, saved.getId(), command.attributes());

        auditEventPublisher.record(AuditEventRequest.success(
                companyId,
                principal.principalId(),
                principal.actorType(),
                "PRODUCT_VARIANT_CREATED",
                "ProductVariant",
                saved.getId(),
                null,
                Map.of("productId", product.getId(), "sku", saved.getSku(), "sellingPrice", saved.getSellingPrice()),
                ipAddress
        ));
        return helper.mapVariantViews(companyId, List.of(saved), Map.of(product.getId(), product)).getFirst();
    }

    @Override
    @Transactional(readOnly = true)
    public ProductVariantView getVariant(AuthenticatedPrincipal principal, UUID variantId) {
        UUID companyId = prepareTenantContext(principal);
        ProductVariantEntity variant = requireVariant(companyId, variantId);
        ProductEntity product = requireProduct(companyId, variant.getProductId());
        return helper.mapVariantViews(companyId, List.of(variant), Map.of(product.getId(), product)).getFirst();
    }

    @Override
    @Transactional
    public ProductVariantView updateVariant(
            AuthenticatedPrincipal principal,
            UUID variantId,
            UpdateProductVariantCommand command,
            String ipAddress
    ) {
        UUID companyId = prepareActiveTenantForMutation(principal);
        ProductVariantEntity variant = requireVariant(companyId, variantId);
        ProductEntity product = requireProduct(companyId, variant.getProductId());

        String normalizedSku = helper.trimToNull(command.sku());
        if (normalizedSku != null
                && !normalizedSku.equalsIgnoreCase(variant.getSku())
                && variantRepository.existsByCompanyIdAndSkuIgnoreCase(companyId, normalizedSku)) {
            throw new ConflictException("DUPLICATE_SKU", "SKU already exists in this company: " + normalizedSku);
        }

        boolean clearBarcode = Boolean.TRUE.equals(command.clearBarcode());
        boolean updateBarcode = clearBarcode || command.barcode() != null;
        String normalizedBarcode = clearBarcode ? null : helper.trimToNull(command.barcode());
        if (normalizedBarcode != null
                && (variant.getBarcode() == null || !normalizedBarcode.equalsIgnoreCase(variant.getBarcode()))
                && variantRepository.existsByCompanyIdAndBarcodeIgnoreCase(companyId, normalizedBarcode)) {
            throw new ConflictException(
                    "DUPLICATE_BARCODE",
                    "Barcode already exists in this company: " + normalizedBarcode
            );
        }

        if (command.unitOfMeasureId() != null) {
            taxonomy.requireActiveUnitOfMeasure(companyId, command.unitOfMeasureId());
        }

        CatalogStatus targetStatus = helper.parseStatus(command.status());
        if (targetStatus == CatalogStatus.ACTIVE
                && variant.getStatus() != CatalogStatus.ACTIVE
                && product.getStatus() != CatalogStatus.ACTIVE) {
            throw new BusinessRuleException(
                    "PRODUCT_NOT_ACTIVE",
                    "Cannot activate a variant while its parent product is inactive"
            );
        }

        Map<String, Object> before = new LinkedHashMap<>();
        before.put("sku", variant.getSku());
        before.put("sellingPrice", variant.getSellingPrice());
        before.put("status", variant.getStatus().name());

        variant.update(
                normalizedSku,
                command.variantName(),
                normalizedBarcode,
                updateBarcode,
                command.sellingPrice(),
                command.unitOfMeasureId(),
                targetStatus
        );
        ProductVariantEntity saved = variantRepository.save(variant);

        Map<String, Object> after = new LinkedHashMap<>();
        after.put("sku", saved.getSku());
        after.put("sellingPrice", saved.getSellingPrice());
        after.put("status", saved.getStatus().name());

        auditEventPublisher.record(AuditEventRequest.success(
                companyId,
                principal.principalId(),
                principal.actorType(),
                "PRODUCT_VARIANT_UPDATED",
                "ProductVariant",
                saved.getId(),
                before,
                after,
                ipAddress
        ));
        return helper.mapVariantViews(companyId, List.of(saved), Map.of(product.getId(), product)).getFirst();
    }

    @Override
    @Transactional
    public ProductVariantView updateVariantStatus(
            AuthenticatedPrincipal principal,
            UUID variantId,
            String targetStatus,
            String ipAddress
    ) {
        CatalogStatus parsed = helper.parseRequiredStatus(targetStatus);
        return updateVariant(
                principal,
                variantId,
                new UpdateProductVariantCommand(null, null, null, Boolean.FALSE, null, null, parsed.name()),
                ipAddress
        );
    }

    // Tracking configuration
    @Override
    @Transactional(readOnly = true)
    public TrackingConfigurationView getTrackingConfiguration(AuthenticatedPrincipal principal, UUID variantId) {
        UUID companyId = prepareTenantContext(principal);
        return taxonomy.getTrackingConfiguration(companyId, variantId);
    }

    @Override
    @Transactional
    public TrackingConfigurationView updateTrackingConfiguration(
            AuthenticatedPrincipal principal,
            UUID variantId,
            TrackingConfigurationCommand command,
            String ipAddress
    ) {
        UUID companyId = prepareActiveTenantForMutation(principal);
        return taxonomy.updateTrackingConfiguration(companyId, principal, variantId, command, ipAddress);
    }

    // Attributes & variant values
    @Override
    @Transactional(readOnly = true)
    public List<ProductAttributeView> listAttributes(AuthenticatedPrincipal principal, String status) {
        UUID companyId = prepareTenantContext(principal);
        return taxonomy.listAttributes(companyId, status);
    }

    @Override
    @Transactional
    public ProductAttributeView createAttribute(
            AuthenticatedPrincipal principal,
            CreateProductAttributeCommand command,
            String ipAddress
    ) {
        UUID companyId = prepareActiveTenantForMutation(principal);
        return taxonomy.createAttribute(companyId, principal, command, ipAddress);
    }

    @Override
    @Transactional
    public ProductAttributeView updateAttribute(
            AuthenticatedPrincipal principal,
            UUID attributeId,
            UpdateProductAttributeCommand command,
            String ipAddress
    ) {
        UUID companyId = prepareActiveTenantForMutation(principal);
        return taxonomy.updateAttribute(companyId, principal, attributeId, command, ipAddress);
    }

    @Override
    @Transactional(readOnly = true)
    public List<VariantAttributeValueView> listVariantAttributeValues(
            AuthenticatedPrincipal principal,
            UUID variantId
    ) {
        UUID companyId = prepareTenantContext(principal);
        return taxonomy.listVariantAttributeValues(companyId, variantId);
    }

    @Override
    @Transactional
    public VariantAttributeValueView upsertVariantAttributeValue(
            AuthenticatedPrincipal principal,
            UUID variantId,
            UUID attributeId,
            UpsertVariantAttributeValueCommand command,
            String ipAddress
    ) {
        UUID companyId = prepareActiveTenantForMutation(principal);
        return taxonomy.upsertVariantAttributeValue(companyId, principal, variantId, attributeId, command, ipAddress);
    }

    @Override
    @Transactional
    public void removeVariantAttributeValue(
            AuthenticatedPrincipal principal,
            UUID variantId,
            UUID attributeId,
            String ipAddress
    ) {
        UUID companyId = prepareActiveTenantForMutation(principal);
        taxonomy.removeVariantAttributeValue(companyId, principal, variantId, attributeId, ipAddress);
    }

    // Product images
    @Override
    @Transactional(readOnly = true)
    public List<ProductImageView> listProductImages(AuthenticatedPrincipal principal, UUID productId) {
        UUID companyId = prepareTenantContext(principal);
        requireProduct(companyId, productId);
        return imageRepository
                .findAllByCompanyIdAndProductIdOrderByDisplayOrderAscCreatedAtAsc(companyId, productId)
                .stream()
                .map(helper::toImageView)
                .toList();
    }

    @Override
    @Transactional
    public ProductImageView addProductImage(
            AuthenticatedPrincipal principal,
            UUID productId,
            CreateProductImageCommand command,
            String ipAddress
    ) {
        UUID companyId = prepareActiveTenantForMutation(principal);
        requireProduct(companyId, productId);
        String url = helper.validateImageUrl(command.imageUrl());
        ProductImageType type = helper.parseImageType(command.imageType());
        int order = command.displayOrder() != null ? command.displayOrder() : 0;

        ProductImageEntity saved = imageRepository.save(new ProductImageEntity(
                companyId,
                productId,
                url,
                type,
                helper.trimToNull(command.altText()),
                order
        ));
        auditEventPublisher.record(AuditEventRequest.success(
                companyId,
                principal.principalId(),
                principal.actorType(),
                "PRODUCT_IMAGE_ADDED",
                "ProductImage",
                saved.getId(),
                null,
                Map.of("productId", productId, "imageType", saved.getImageType().name()),
                ipAddress
        ));
        return helper.toImageView(saved);
    }

    @Override
    @Transactional
    public ProductImageView updateProductImage(
            AuthenticatedPrincipal principal,
            UUID productId,
            UUID imageId,
            UpdateProductImageCommand command,
            String ipAddress
    ) {
        UUID companyId = prepareActiveTenantForMutation(principal);
        requireProduct(companyId, productId);
        ProductImageEntity image = imageRepository.findByIdAndCompanyIdAndProductId(imageId, companyId, productId)
                .orElseThrow(() -> new ResourceNotFoundException("ProductImage", imageId));

        String validatedUrl = command.imageUrl() != null && !command.imageUrl().isBlank()
                ? helper.validateImageUrl(command.imageUrl())
                : null;
        ProductImageType imageType = helper.parseImageType(command.imageType());
        image.update(validatedUrl, imageType, command.altText(), command.displayOrder());
        ProductImageEntity saved = imageRepository.save(image);

        auditEventPublisher.record(AuditEventRequest.success(
                companyId,
                principal.principalId(),
                principal.actorType(),
                "PRODUCT_IMAGE_UPDATED",
                "ProductImage",
                saved.getId(),
                null,
                Map.of("productId", productId, "imageType", saved.getImageType().name(), "displayOrder", saved.getDisplayOrder()),
                ipAddress
        ));
        return helper.toImageView(saved);
    }

    @Override
    @Transactional
    public void deleteProductImage(
            AuthenticatedPrincipal principal,
            UUID productId,
            UUID imageId,
            String ipAddress
    ) {
        UUID companyId = prepareActiveTenantForMutation(principal);
        requireProduct(companyId, productId);
        ProductImageEntity image = imageRepository.findByIdAndCompanyIdAndProductId(imageId, companyId, productId)
                .orElseThrow(() -> new ResourceNotFoundException("ProductImage", imageId));
        imageRepository.delete(image);

        auditEventPublisher.record(AuditEventRequest.success(
                companyId,
                principal.principalId(),
                principal.actorType(),
                "PRODUCT_IMAGE_DELETED",
                "ProductImage",
                image.getId(),
                Map.of("productId", productId, "imageUrl", image.getImageUrl()),
                null,
                ipAddress
        ));
    }

    private UUID prepareTenantContext(AuthenticatedPrincipal principal) {
        UUID companyId = helper.requireCompanyId(principal);
        tenantContextPort.applyTransactionTenantContext(companyId);
        return companyId;
    }

    private UUID prepareActiveTenantForMutation(AuthenticatedPrincipal principal) {
        UUID companyId = helper.requireCompanyId(principal);
        companyManagementPort.requireActiveCompany(companyId);
        tenantContextPort.applyTransactionTenantContext(companyId);
        return companyId;
    }

    private ProductEntity requireProduct(UUID companyId, UUID productId) {
        return productRepository.findByIdAndCompanyId(productId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Product", productId));
    }

    private ProductVariantEntity requireVariant(UUID companyId, UUID variantId) {
        return variantRepository.findByIdAndCompanyId(variantId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("ProductVariant", variantId));
    }
}

