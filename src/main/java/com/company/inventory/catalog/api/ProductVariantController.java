package com.company.inventory.catalog.api;

import com.company.inventory.catalog.application.CatalogService;
import com.company.inventory.catalog.application.CatalogService.ProductVariantView;
import com.company.inventory.catalog.application.CatalogService.TrackingConfigurationCommand;
import com.company.inventory.catalog.application.CatalogService.TrackingConfigurationView;
import com.company.inventory.catalog.application.CatalogService.UpdateProductVariantCommand;
import com.company.inventory.catalog.application.CatalogService.UpsertVariantAttributeValueCommand;
import com.company.inventory.catalog.application.CatalogService.VariantAttributeValueView;
import com.company.inventory.catalog.application.VariantFilterCriteria;
import com.company.inventory.common.api.ApiPaths;
import com.company.inventory.common.api.ApiResponse;
import com.company.inventory.common.api.PageableFactory;
import com.company.inventory.common.api.PagedResponse;
import com.company.inventory.common.application.security.AuthenticatedPrincipal;
import com.company.inventory.common.config.AppProperties;
import com.company.inventory.common.config.OpenApiConfig;
import com.company.inventory.common.web.HttpRequestMetadata;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping(ApiPaths.VARIANTS_BASE)
@Tag(name = "Product Variants", description = "Company-scoped SKUs, pricing, tracking rules, and attribute values")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME)
public class ProductVariantController {

    private static final Map<String, String> ALLOWED_SORT_FIELDS = Map.of(
            "sku", "sku",
            "variantName", "variantName",
            "sellingPrice", "sellingPrice",
            "status", "status",
            "createdAt", "createdAt",
            "updatedAt", "updatedAt"
    );

    private final CatalogService catalogService;
    private final AppProperties appProperties;

    public ProductVariantController(CatalogService catalogService, AppProperties appProperties) {
        this.catalogService = catalogService;
        this.appProperties = appProperties;
    }

    @GetMapping
    @PreAuthorize("@authz.hasCompanyPermission('PRODUCT_VIEW')")
    @Operation(summary = "List and filter product variants in the active company")
    public ResponseEntity<ApiResponse<PagedResponse<ProductVariantView>>> listVariants(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            VariantFilterCriteria criteria,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size,
            @RequestParam(required = false) String sort
    ) {
        Pageable pageable = PageableFactory.build(
                page,
                size,
                sort,
                appProperties.pagination().defaultSize(),
                appProperties.pagination().maxSize(),
                ALLOWED_SORT_FIELDS,
                Sort.by(Sort.Direction.ASC, "sku")
        );
        return ResponseEntity.ok(ApiResponse.ok(
                "Product variants retrieved successfully",
                catalogService.listVariants(principal, criteria != null ? criteria : new VariantFilterCriteria(), pageable)
        ));
    }

    @GetMapping("/{variantId}")
    @PreAuthorize("@authz.hasCompanyPermission('PRODUCT_VIEW')")
    @Operation(summary = "Retrieve a product variant by identifier")
    public ResponseEntity<ApiResponse<ProductVariantView>> getVariant(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID variantId
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Product variant retrieved successfully",
                catalogService.getVariant(principal, variantId)
        ));
    }

    @PatchMapping("/{variantId}")
    @PreAuthorize("@authz.hasCompanyPermission('PRODUCT_UPDATE')")
    @Operation(summary = "Update a product variant's SKU, pricing, UoM, or status")
    public ResponseEntity<ApiResponse<ProductVariantView>> updateVariant(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID variantId,
            @Valid @RequestBody UpdateProductVariantCommand command,
            HttpServletRequest request
    ) {
        ProductVariantView updated = catalogService.updateVariant(
                principal, variantId, command, HttpRequestMetadata.clientIp(request)
        );
        return ResponseEntity.ok(ApiResponse.ok("Product variant updated successfully", updated));
    }

    @PostMapping("/{variantId}/activate")
    @PreAuthorize("@authz.hasCompanyPermission('PRODUCT_UPDATE')")
    @Operation(summary = "Activate a product variant")
    public ResponseEntity<ApiResponse<ProductVariantView>> activateVariant(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID variantId,
            HttpServletRequest request
    ) {
        ProductVariantView updated = catalogService.updateVariantStatus(
                principal, variantId, "ACTIVE", HttpRequestMetadata.clientIp(request)
        );
        return ResponseEntity.ok(ApiResponse.ok("Product variant activated successfully", updated));
    }

    @PostMapping("/{variantId}/deactivate")
    @PreAuthorize("@authz.hasCompanyPermission('PRODUCT_UPDATE')")
    @Operation(summary = "Deactivate a product variant")
    public ResponseEntity<ApiResponse<ProductVariantView>> deactivateVariant(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID variantId,
            HttpServletRequest request
    ) {
        ProductVariantView updated = catalogService.updateVariantStatus(
                principal, variantId, "INACTIVE", HttpRequestMetadata.clientIp(request)
        );
        return ResponseEntity.ok(ApiResponse.ok("Product variant deactivated successfully", updated));
    }

    @GetMapping("/{variantId}/tracking-configuration")
    @PreAuthorize("@authz.hasCompanyPermission('PRODUCT_VIEW')")
    @Operation(summary = "Retrieve inventory tracking configuration for a variant")
    public ResponseEntity<ApiResponse<TrackingConfigurationView>> getTrackingConfiguration(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID variantId
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Tracking configuration retrieved successfully",
                catalogService.getTrackingConfiguration(principal, variantId)
        ));
    }

    @PutMapping("/{variantId}/tracking-configuration")
    @PreAuthorize("@authz.hasCompanyPermission('PRODUCT_UPDATE')")
    @Operation(summary = "Update inventory tracking configuration for a variant")
    public ResponseEntity<ApiResponse<TrackingConfigurationView>> updateTrackingConfiguration(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID variantId,
            @Valid @RequestBody TrackingConfigurationCommand command,
            HttpServletRequest request
    ) {
        TrackingConfigurationView updated = catalogService.updateTrackingConfiguration(
                principal, variantId, command, HttpRequestMetadata.clientIp(request)
        );
        return ResponseEntity.ok(ApiResponse.ok("Tracking configuration updated successfully", updated));
    }

    @GetMapping("/{variantId}/attributes")
    @PreAuthorize("@authz.hasCompanyPermission('PRODUCT_VIEW')")
    @Operation(summary = "List attribute values assigned to a product variant")
    public ResponseEntity<ApiResponse<List<VariantAttributeValueView>>> listVariantAttributeValues(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID variantId
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Variant attribute values retrieved successfully",
                catalogService.listVariantAttributeValues(principal, variantId)
        ));
    }

    @PutMapping("/{variantId}/attributes/{attributeId}")
    @PreAuthorize("@authz.hasCompanyPermission('PRODUCT_UPDATE')")
    @Operation(summary = "Assign or update an attribute value on a product variant")
    public ResponseEntity<ApiResponse<VariantAttributeValueView>> upsertVariantAttributeValue(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID variantId,
            @PathVariable UUID attributeId,
            @Valid @RequestBody UpsertVariantAttributeValueCommand command,
            HttpServletRequest request
    ) {
        VariantAttributeValueView saved = catalogService.upsertVariantAttributeValue(
                principal, variantId, attributeId, command, HttpRequestMetadata.clientIp(request)
        );
        return ResponseEntity.ok(ApiResponse.ok("Variant attribute value saved successfully", saved));
    }

    @DeleteMapping("/{variantId}/attributes/{attributeId}")
    @PreAuthorize("@authz.hasCompanyPermission('PRODUCT_UPDATE')")
    @Operation(summary = "Remove an attribute value from a product variant")
    public ResponseEntity<ApiResponse<Void>> removeVariantAttributeValue(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID variantId,
            @PathVariable UUID attributeId,
            HttpServletRequest request
    ) {
        catalogService.removeVariantAttributeValue(
                principal, variantId, attributeId, HttpRequestMetadata.clientIp(request)
        );
        return ResponseEntity.ok(ApiResponse.ok("Variant attribute value removed successfully", null));
    }
}

