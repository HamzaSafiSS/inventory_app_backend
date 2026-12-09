package com.company.inventory.catalog.api;

import com.company.inventory.catalog.application.CatalogService;
import com.company.inventory.catalog.application.CatalogService.CreateProductCommand;
import com.company.inventory.catalog.application.CatalogService.CreateProductImageCommand;
import com.company.inventory.catalog.application.CatalogService.CreateProductVariantCommand;
import com.company.inventory.catalog.application.CatalogService.ProductDetailView;
import com.company.inventory.catalog.application.CatalogService.ProductImageView;
import com.company.inventory.catalog.application.CatalogService.ProductVariantView;
import com.company.inventory.catalog.application.CatalogService.ProductView;
import com.company.inventory.catalog.application.CatalogService.UpdateProductCommand;
import com.company.inventory.catalog.application.CatalogService.UpdateProductImageCommand;
import com.company.inventory.catalog.application.ProductFilterCriteria;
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
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping(ApiPaths.PRODUCTS_BASE)
@Tag(name = "Products", description = "Company-scoped product catalog, variants, and product images")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME)
public class ProductController {

    private static final Map<String, String> ALLOWED_SORT_FIELDS = Map.of(
            "productName", "productName",
            "brand", "brand",
            "status", "status",
            "createdAt", "createdAt",
            "updatedAt", "updatedAt"
    );

    private final CatalogService catalogService;
    private final AppProperties appProperties;

    public ProductController(CatalogService catalogService, AppProperties appProperties) {
        this.catalogService = catalogService;
        this.appProperties = appProperties;
    }

    @GetMapping
    @PreAuthorize("@authz.hasCompanyPermission('PRODUCT_VIEW')")
    @Operation(summary = "List and filter products belonging to the active company")
    public ResponseEntity<ApiResponse<PagedResponse<ProductView>>> listProducts(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            ProductFilterCriteria criteria,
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
                Sort.by(Sort.Direction.ASC, "productName")
        );
        return ResponseEntity.ok(ApiResponse.ok(
                "Products retrieved successfully",
                catalogService.listProducts(principal, criteria != null ? criteria : new ProductFilterCriteria(), pageable)
        ));
    }

    @PostMapping
    @PreAuthorize("@authz.hasCompanyPermission('PRODUCT_CREATE')")
    @Operation(summary = "Create a product in the active company")
    public ResponseEntity<ApiResponse<ProductView>> createProduct(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @Valid @RequestBody CreateProductCommand command,
            HttpServletRequest request
    ) {
        ProductView created = catalogService.createProduct(
                principal, command, HttpRequestMetadata.clientIp(request)
        );
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Product created successfully", created));
    }

    @GetMapping("/{productId}")
    @PreAuthorize("@authz.hasCompanyPermission('PRODUCT_VIEW')")
    @Operation(summary = "Get product details including variants and images")
    public ResponseEntity<ApiResponse<ProductDetailView>> getProduct(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID productId
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Product retrieved successfully",
                catalogService.getProduct(principal, productId)
        ));
    }

    @PatchMapping("/{productId}")
    @PreAuthorize("@authz.hasCompanyPermission('PRODUCT_UPDATE')")
    @Operation(summary = "Update a product's category, metadata, or status")
    public ResponseEntity<ApiResponse<ProductView>> updateProduct(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID productId,
            @Valid @RequestBody UpdateProductCommand command,
            HttpServletRequest request
    ) {
        ProductView updated = catalogService.updateProduct(
                principal, productId, command, HttpRequestMetadata.clientIp(request)
        );
        return ResponseEntity.ok(ApiResponse.ok("Product updated successfully", updated));
    }

    @PostMapping("/{productId}/activate")
    @PreAuthorize("@authz.hasCompanyPermission('PRODUCT_UPDATE')")
    @Operation(summary = "Activate a product in the active company")
    public ResponseEntity<ApiResponse<ProductView>> activateProduct(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID productId,
            HttpServletRequest request
    ) {
        ProductView updated = catalogService.updateProductStatus(
                principal, productId, "ACTIVE", HttpRequestMetadata.clientIp(request)
        );
        return ResponseEntity.ok(ApiResponse.ok("Product activated successfully", updated));
    }

    @PostMapping("/{productId}/deactivate")
    @PreAuthorize("@authz.hasCompanyPermission('PRODUCT_UPDATE')")
    @Operation(summary = "Deactivate a product in the active company")
    public ResponseEntity<ApiResponse<ProductView>> deactivateProduct(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID productId,
            HttpServletRequest request
    ) {
        ProductView updated = catalogService.updateProductStatus(
                principal, productId, "INACTIVE", HttpRequestMetadata.clientIp(request)
        );
        return ResponseEntity.ok(ApiResponse.ok("Product deactivated successfully", updated));
    }

    @GetMapping("/{productId}/variants")
    @PreAuthorize("@authz.hasCompanyPermission('PRODUCT_VIEW')")
    @Operation(summary = "List variants belonging to a product")
    public ResponseEntity<ApiResponse<List<ProductVariantView>>> listProductVariants(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID productId
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Product variants retrieved successfully",
                catalogService.listProductVariants(principal, productId)
        ));
    }

    @PostMapping("/{productId}/variants")
    @PreAuthorize("@authz.hasCompanyPermission('PRODUCT_CREATE')")
    @Operation(summary = "Create a SKU variant under a product")
    public ResponseEntity<ApiResponse<ProductVariantView>> createVariant(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID productId,
            @Valid @RequestBody CreateProductVariantCommand command,
            HttpServletRequest request
    ) {
        ProductVariantView created = catalogService.createVariant(
                principal, productId, command, HttpRequestMetadata.clientIp(request)
        );
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Product variant created successfully", created));
    }

    @GetMapping("/{productId}/images")
    @PreAuthorize("@authz.hasCompanyPermission('PRODUCT_VIEW')")
    @Operation(summary = "List images attached to a product")
    public ResponseEntity<ApiResponse<List<ProductImageView>>> listProductImages(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID productId
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Product images retrieved successfully",
                catalogService.listProductImages(principal, productId)
        ));
    }

    @PostMapping("/{productId}/images")
    @PreAuthorize("@authz.hasAnyCompanyPermission('PRODUCT_CREATE', 'PRODUCT_UPDATE')")
    @Operation(summary = "Add an image to a product")
    public ResponseEntity<ApiResponse<ProductImageView>> addProductImage(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID productId,
            @Valid @RequestBody CreateProductImageCommand command,
            HttpServletRequest request
    ) {
        ProductImageView created = catalogService.addProductImage(
                principal, productId, command, HttpRequestMetadata.clientIp(request)
        );
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Product image added successfully", created));
    }

    @PatchMapping("/{productId}/images/{imageId}")
    @PreAuthorize("@authz.hasCompanyPermission('PRODUCT_UPDATE')")
    @Operation(summary = "Update a product image")
    public ResponseEntity<ApiResponse<ProductImageView>> updateProductImage(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID productId,
            @PathVariable UUID imageId,
            @Valid @RequestBody UpdateProductImageCommand command,
            HttpServletRequest request
    ) {
        ProductImageView updated = catalogService.updateProductImage(
                principal, productId, imageId, command, HttpRequestMetadata.clientIp(request)
        );
        return ResponseEntity.ok(ApiResponse.ok("Product image updated successfully", updated));
    }

    @DeleteMapping("/{productId}/images/{imageId}")
    @PreAuthorize("@authz.hasCompanyPermission('PRODUCT_UPDATE')")
    @Operation(summary = "Remove a product image")
    public ResponseEntity<ApiResponse<Void>> deleteProductImage(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID productId,
            @PathVariable UUID imageId,
            HttpServletRequest request
    ) {
        catalogService.deleteProductImage(
                principal, productId, imageId, HttpRequestMetadata.clientIp(request)
        );
        return ResponseEntity.ok(ApiResponse.ok("Product image deleted successfully", null));
    }
}

