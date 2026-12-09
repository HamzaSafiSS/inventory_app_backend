package com.company.inventory.organization.api;

import com.company.inventory.common.api.ApiPaths;
import com.company.inventory.common.api.ApiResponse;
import com.company.inventory.common.application.security.AuthenticatedPrincipal;
import com.company.inventory.common.config.OpenApiConfig;
import com.company.inventory.common.web.HttpRequestMetadata;
import com.company.inventory.organization.application.CreateWarehouseCommand;
import com.company.inventory.organization.application.OrganizationService;
import com.company.inventory.organization.application.UpdateWarehouseCommand;
import com.company.inventory.organization.application.WarehouseView;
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

/**
 * Warehouse endpoints enforcing company membership, branch ownership, and warehouse-level scope.
 */
@RestController
@RequestMapping(ApiPaths.WAREHOUSES_BASE)
@Tag(name = "Warehouses", description = "Company warehouse management and location-scoped access")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME)
public class WarehouseController {

    private final OrganizationService organizationService;

    public WarehouseController(OrganizationService organizationService) {
        this.organizationService = organizationService;
    }

    @GetMapping
    @PreAuthorize("@authz.hasCompanyPermission('WAREHOUSE_VIEW')")
    @Operation(summary = "List warehouses within the user's authorized company and location scope")
    public ResponseEntity<ApiResponse<List<WarehouseView>>> listWarehouses(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @RequestParam(required = false) UUID branchId
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Warehouses retrieved successfully",
                organizationService.listWarehouses(principal, branchId)
        ));
    }

    @PostMapping
    @PreAuthorize("@authz.hasCompanyPermission('WAREHOUSE_MANAGE')")
    @Operation(summary = "Create a warehouse under a company branch")
    public ResponseEntity<ApiResponse<WarehouseView>> createWarehouse(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @Valid @RequestBody CreateWarehouseCommand command,
            HttpServletRequest request
    ) {
        WarehouseView created = organizationService.createWarehouse(
                principal, command, HttpRequestMetadata.clientIp(request)
        );
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Warehouse created successfully", created));
    }

    @GetMapping("/{warehouseId}")
    @PreAuthorize("@authz.hasCompanyPermission('WAREHOUSE_VIEW') and @authz.canAccessWarehouse(#warehouseId)")
    @Operation(summary = "Retrieve an authorized warehouse")
    public ResponseEntity<ApiResponse<WarehouseView>> getWarehouse(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID warehouseId
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Warehouse retrieved successfully",
                organizationService.getWarehouse(principal, warehouseId)
        ));
    }

    @PatchMapping("/{warehouseId}")
    @PreAuthorize("@authz.hasCompanyPermission('WAREHOUSE_MANAGE') and @authz.canAccessWarehouse(#warehouseId)")
    @Operation(summary = "Update an authorized warehouse")
    public ResponseEntity<ApiResponse<WarehouseView>> updateWarehouse(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID warehouseId,
            @Valid @RequestBody UpdateWarehouseCommand command,
            HttpServletRequest request
    ) {
        WarehouseView updated = organizationService.updateWarehouse(
                principal, warehouseId, command, HttpRequestMetadata.clientIp(request)
        );
        return ResponseEntity.ok(ApiResponse.ok("Warehouse updated successfully", updated));
    }

    @PostMapping("/{warehouseId}/activate")
    @PreAuthorize("@authz.hasCompanyPermission('WAREHOUSE_MANAGE') and @authz.canAccessWarehouse(#warehouseId)")
    @Operation(summary = "Activate an authorized warehouse belonging to an active branch")
    public ResponseEntity<ApiResponse<WarehouseView>> activateWarehouse(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID warehouseId,
            HttpServletRequest request
    ) {
        WarehouseView updated = organizationService.updateWarehouse(
                principal,
                warehouseId,
                new UpdateWarehouseCommand(null, null, "ACTIVE"),
                HttpRequestMetadata.clientIp(request)
        );
        return ResponseEntity.ok(ApiResponse.ok("Warehouse activated successfully", updated));
    }

    @PostMapping("/{warehouseId}/deactivate")
    @PreAuthorize("@authz.hasCompanyPermission('WAREHOUSE_MANAGE') and @authz.canAccessWarehouse(#warehouseId)")
    @Operation(summary = "Deactivate an authorized warehouse while preserving history")
    public ResponseEntity<ApiResponse<WarehouseView>> deactivateWarehouse(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID warehouseId,
            HttpServletRequest request
    ) {
        WarehouseView updated = organizationService.updateWarehouse(
                principal,
                warehouseId,
                new UpdateWarehouseCommand(null, null, "INACTIVE"),
                HttpRequestMetadata.clientIp(request)
        );
        return ResponseEntity.ok(ApiResponse.ok("Warehouse deactivated successfully", updated));
    }
}

