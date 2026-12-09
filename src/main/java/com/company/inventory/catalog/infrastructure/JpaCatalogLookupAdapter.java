package com.company.inventory.catalog.infrastructure;

import com.company.inventory.catalog.application.CatalogLookupPort;
import com.company.inventory.catalog.domain.CatalogStatus;
import com.company.inventory.catalog.domain.ProductEntity;
import com.company.inventory.catalog.domain.ProductTrackingConfigurationEntity;
import com.company.inventory.catalog.domain.ProductVariantEntity;
import com.company.inventory.common.exception.BusinessRuleException;
import com.company.inventory.common.exception.ResourceNotFoundException;
import com.company.inventory.tenant.application.TenantContextPort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
class JpaCatalogLookupAdapter implements CatalogLookupPort {

    private final ProductVariantRepository variantRepository;
    private final ProductRepository productRepository;
    private final ProductTrackingConfigurationRepository trackingRepository;
    private final TenantContextPort tenantContextPort;

    JpaCatalogLookupAdapter(
            ProductVariantRepository variantRepository,
            ProductRepository productRepository,
            ProductTrackingConfigurationRepository trackingRepository,
            TenantContextPort tenantContextPort
    ) {
        this.variantRepository = variantRepository;
        this.productRepository = productRepository;
        this.trackingRepository = trackingRepository;
        this.tenantContextPort = tenantContextPort;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<ProductVariantSummary> findVariant(UUID companyId, UUID variantId) {
        tenantContextPort.applyTransactionTenantContext(companyId);
        return variantRepository.findByIdAndCompanyId(variantId, companyId)
                .map(variant -> toSummary(companyId, variant));
    }

    @Override
    @Transactional(readOnly = true)
    public Map<UUID, ProductVariantSummary> findVariants(UUID companyId, Collection<UUID> variantIds) {
        if (variantIds == null || variantIds.isEmpty()) {
            return Map.of();
        }
        tenantContextPort.applyTransactionTenantContext(companyId);
        List<ProductVariantEntity> variants = variantRepository.findAllByCompanyIdAndIdIn(companyId, variantIds);
        if (variants.isEmpty()) {
            return Map.of();
        }
        Set<UUID> productIds = variants.stream().map(ProductVariantEntity::getProductId).collect(Collectors.toSet());
        Map<UUID, ProductEntity> productsById = productRepository.findAllByCompanyIdAndIdIn(companyId, productIds)
                .stream()
                .collect(Collectors.toMap(ProductEntity::getId, p -> p));
        Map<UUID, ProductVariantSummary> result = new LinkedHashMap<>();
        for (ProductVariantEntity variant : variants) {
            result.put(variant.getId(), toSummary(variant, productsById.get(variant.getProductId())));
        }
        return Map.copyOf(result);
    }

    @Override
    @Transactional(readOnly = true)
    public ProductVariantSummary requireVariant(UUID companyId, UUID variantId) {
        return findVariant(companyId, variantId)
                .orElseThrow(() -> new ResourceNotFoundException("ProductVariant", variantId));
    }

    @Override
    @Transactional(readOnly = true)
    public ProductVariantSummary requireActiveVariant(UUID companyId, UUID variantId) {
        tenantContextPort.applyTransactionTenantContext(companyId);
        ProductVariantEntity variant = variantRepository.findByIdAndCompanyId(variantId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("ProductVariant", variantId));
        ProductEntity product = productRepository.findByIdAndCompanyId(variant.getProductId(), companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Product", variant.getProductId()));
        if (variant.getStatus() != CatalogStatus.ACTIVE || product.getStatus() != CatalogStatus.ACTIVE) {
            throw new BusinessRuleException(
                    "VARIANT_NOT_ACTIVE",
                    "Product variant and parent product must both be ACTIVE"
            );
        }
        return toSummary(variant, product);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<TrackingConfigurationSummary> findTrackingConfiguration(UUID companyId, UUID variantId) {
        tenantContextPort.applyTransactionTenantContext(companyId);
        return trackingRepository.findByCompanyIdAndProductVariantId(companyId, variantId)
                .map(cfg -> new TrackingConfigurationSummary(
                        cfg.getProductVariantId(),
                        cfg.isQuantityTrackingEnabled(),
                        cfg.isSerialTrackingEnabled(),
                        cfg.isBatchTrackingEnabled(),
                        cfg.isExpiryTrackingEnabled()
                ));
    }

    @Override
    @Transactional(readOnly = true)
    public TrackingConfigurationSummary requireTrackingConfiguration(UUID companyId, UUID variantId) {
        return findTrackingConfiguration(companyId, variantId)
                .orElseGet(() -> {
                    requireVariant(companyId, variantId);
                    return new TrackingConfigurationSummary(variantId, true, false, false, false);
                });
    }

    private ProductVariantSummary toSummary(UUID companyId, ProductVariantEntity variant) {
        ProductEntity product = productRepository.findByIdAndCompanyId(variant.getProductId(), companyId)
                .orElse(null);
        return toSummary(variant, product);
    }

    private ProductVariantSummary toSummary(ProductVariantEntity variant, ProductEntity product) {
        return new ProductVariantSummary(
                variant.getId(),
                variant.getCompanyId(),
                variant.getProductId(),
                variant.getSku(),
                variant.getVariantName(),
                product != null ? product.getProductName() : null,
                variant.getSellingPrice(),
                variant.getCurrency(),
                variant.getUnitOfMeasureId(),
                variant.getStatus().name()
        );
    }
}

