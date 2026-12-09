package com.company.inventory.catalog.api;

import com.company.inventory.catalog.application.CatalogService;
import com.company.inventory.catalog.application.CatalogService.CreateUnitOfMeasureCommand;
import com.company.inventory.catalog.application.CatalogService.UnitOfMeasureView;
import com.company.inventory.catalog.application.CatalogService.UpdateUnitOfMeasureCommand;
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
@RequestMapping(ApiPaths.UNITS_OF_MEASURE_BASE)
@Tag(name = "Units of Measure", description = "Company-scoped measurement units for product variants")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME)
public class UnitOfMeasureController {

    private final CatalogService catalogService;

    public UnitOfMeasureController(CatalogService catalogService) {
        this.catalogService = catalogService;
    }

    @GetMapping
    @PreAuthorize("@authz.hasCompanyPermission('PRODUCT_VIEW')")
    @Operation(summary = "List units of measure in the active company")
    public ResponseEntity<ApiResponse<List<UnitOfMeasureView>>> listUnitsOfMeasure(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String search
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Units of measure retrieved successfully",
                catalogService.listUnitsOfMeasure(principal, status, search)
        ));
    }

    @PostMapping
    @PreAuthorize("@authz.hasCompanyPermission('PRODUCT_CREATE')")
    @Operation(summary = "Create a unit of measure in the active company")
    public ResponseEntity<ApiResponse<UnitOfMeasureView>> createUnitOfMeasure(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @Valid @RequestBody CreateUnitOfMeasureCommand command,
            HttpServletRequest request
    ) {
        UnitOfMeasureView created = catalogService.createUnitOfMeasure(
                principal, command, HttpRequestMetadata.clientIp(request)
        );
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Unit of measure created successfully", created));
    }

    @GetMapping("/{unitId}")
    @PreAuthorize("@authz.hasCompanyPermission('PRODUCT_VIEW')")
    @Operation(summary = "Get a unit of measure by identifier")
    public ResponseEntity<ApiResponse<UnitOfMeasureView>> getUnitOfMeasure(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID unitId
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Unit of measure retrieved successfully",
                catalogService.getUnitOfMeasure(principal, unitId)
        ));
    }

    @PatchMapping("/{unitId}")
    @PreAuthorize("@authz.hasCompanyPermission('PRODUCT_UPDATE')")
    @Operation(summary = "Update a unit of measure name, symbol, or status")
    public ResponseEntity<ApiResponse<UnitOfMeasureView>> updateUnitOfMeasure(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID unitId,
            @Valid @RequestBody UpdateUnitOfMeasureCommand command,
            HttpServletRequest request
    ) {
        UnitOfMeasureView updated = catalogService.updateUnitOfMeasure(
                principal, unitId, command, HttpRequestMetadata.clientIp(request)
        );
        return ResponseEntity.ok(ApiResponse.ok("Unit of measure updated successfully", updated));
    }
}

