package com.company.inventory.catalog.api;

import com.company.inventory.catalog.application.CatalogService;
import com.company.inventory.catalog.application.CatalogService.CategoryView;
import com.company.inventory.catalog.application.CatalogService.CreateCategoryCommand;
import com.company.inventory.catalog.application.CatalogService.UpdateCategoryCommand;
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
@RequestMapping(ApiPaths.CATEGORIES_BASE)
@Tag(name = "Product Categories", description = "Company-scoped hierarchical product categories")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME)
public class CategoryController {

    private final CatalogService catalogService;

    public CategoryController(CatalogService catalogService) {
        this.catalogService = catalogService;
    }

    @GetMapping
    @PreAuthorize("@authz.hasCompanyPermission('PRODUCT_VIEW')")
    @Operation(summary = "List product categories in the active company")
    public ResponseEntity<ApiResponse<List<CategoryView>>> listCategories(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String search
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Categories retrieved successfully",
                catalogService.listCategories(principal, status, search)
        ));
    }

    @PostMapping
    @PreAuthorize("@authz.hasCompanyPermission('PRODUCT_CREATE')")
    @Operation(summary = "Create a product category in the active company")
    public ResponseEntity<ApiResponse<CategoryView>> createCategory(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @Valid @RequestBody CreateCategoryCommand command,
            HttpServletRequest request
    ) {
        CategoryView created = catalogService.createCategory(
                principal, command, HttpRequestMetadata.clientIp(request)
        );
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Category created successfully", created));
    }

    @GetMapping("/{categoryId}")
    @PreAuthorize("@authz.hasCompanyPermission('PRODUCT_VIEW')")
    @Operation(summary = "Get a category by identifier")
    public ResponseEntity<ApiResponse<CategoryView>> getCategory(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID categoryId
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Category retrieved successfully",
                catalogService.getCategory(principal, categoryId)
        ));
    }

    @PatchMapping("/{categoryId}")
    @PreAuthorize("@authz.hasCompanyPermission('PRODUCT_UPDATE')")
    @Operation(summary = "Update a category name, parent hierarchy, or status")
    public ResponseEntity<ApiResponse<CategoryView>> updateCategory(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID categoryId,
            @Valid @RequestBody UpdateCategoryCommand command,
            HttpServletRequest request
    ) {
        CategoryView updated = catalogService.updateCategory(
                principal, categoryId, command, HttpRequestMetadata.clientIp(request)
        );
        return ResponseEntity.ok(ApiResponse.ok("Category updated successfully", updated));
    }
}

