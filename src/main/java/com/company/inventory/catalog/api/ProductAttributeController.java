package com.company.inventory.catalog.api;

import com.company.inventory.catalog.application.CatalogService;
import com.company.inventory.catalog.application.CatalogService.CreateProductAttributeCommand;
import com.company.inventory.catalog.application.CatalogService.ProductAttributeView;
import com.company.inventory.catalog.application.CatalogService.UpdateProductAttributeCommand;
import com.company.inventory.common.api.ApiPaths;
import com.company.inventory.common.api.ApiResponse;
import com.company.inventory.common.application.security.AuthenticatedPrincipal;
import com.company.inventory.common.config.OpenApiConfig;
import com.company.inventory.common.web.HttpRequestMetadata;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping(ApiPaths.ATTRIBUTES_BASE)
@Tag(name = "Product Attributes", description = "Company-scoped attribute definitions for product variants")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME)
public class ProductAttributeController {

    private final CatalogService catalogService;

    public ProductAttributeController(CatalogService catalogService) {
        this.catalogService = catalogService;
    }

    @GetMapping
    @PreAuthorize("@authz.hasCompanyPermission('PRODUCT_VIEW')")
    @Operation(summary = "List product attributes in the active company")
    public ResponseEntity<ApiResponse<List<ProductAttributeView>>> listAttributes(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @RequestParam(required = false) String status
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Product attributes retrieved successfully",
                catalogService.listAttributes(principal, status)
        ));
    }

    @PostMapping
    @PreAuthorize("@authz.hasCompanyPermission('PRODUCT_CREATE')")
    @Operation(summary = "Define a new product attribute")
    public ResponseEntity<ApiResponse<ProductAttributeView>> createAttribute(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @Valid @RequestBody CreateProductAttributeCommand command,
            HttpServletRequest request
    ) {
        ProductAttributeView created = catalogService.createAttribute(
                principal, command, HttpRequestMetadata.clientIp(request)
        );
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Product attribute created successfully", created));
    }

    @PatchMapping("/{attributeId}")
    @PreAuthorize("@authz.hasCompanyPermission('PRODUCT_UPDATE')")
    @Operation(summary = "Update a product attribute definition or status")
    public ResponseEntity<ApiResponse<ProductAttributeView>> updateAttribute(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID attributeId,
            @Valid @RequestBody UpdateProductAttributeCommand command,
            HttpServletRequest request
    ) {
        ProductAttributeView updated = catalogService.updateAttribute(
                principal, attributeId, command, HttpRequestMetadata.clientIp(request)
        );
        return ResponseEntity.ok(ApiResponse.ok("Product attribute updated successfully", updated));
    }
}

