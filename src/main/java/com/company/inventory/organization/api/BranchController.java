package com.company.inventory.organization.api;

import com.company.inventory.common.api.ApiPaths;
import com.company.inventory.common.api.ApiResponse;
import com.company.inventory.common.application.security.AuthenticatedPrincipal;
import com.company.inventory.common.config.OpenApiConfig;
import com.company.inventory.common.web.HttpRequestMetadata;
import com.company.inventory.organization.application.BranchView;
import com.company.inventory.organization.application.CreateBranchCommand;
import com.company.inventory.organization.application.OrganizationService;
import com.company.inventory.organization.application.UpdateBranchCommand;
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
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Branch management endpoints enforcing company membership and branch location scope (Phase 2.5 Section 7.3).
 */
@RestController
@RequestMapping(ApiPaths.BRANCHES_BASE)
@Tag(name = "Branches", description = "Company branch management and scoped lookup")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME)
public class BranchController {

    private final OrganizationService organizationService;

    public BranchController(OrganizationService organizationService) {
        this.organizationService = organizationService;
    }

    @GetMapping
    @PreAuthorize("@authz.hasCompanyPermission('BRANCH_VIEW')")
    @Operation(summary = "List branches within the user's authorized company and location scope")
    public ResponseEntity<ApiResponse<List<BranchView>>> listBranches(
            @AuthenticationPrincipal AuthenticatedPrincipal principal
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Branches retrieved successfully",
                organizationService.listBranches(principal)
        ));
    }

    @PostMapping
    @PreAuthorize("@authz.hasCompanyPermission('BRANCH_MANAGE')")
    @Operation(summary = "Create a branch in the active company")
    public ResponseEntity<ApiResponse<BranchView>> createBranch(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @Valid @RequestBody CreateBranchCommand command,
            HttpServletRequest request
    ) {
        BranchView created = organizationService.createBranch(principal, command, HttpRequestMetadata.clientIp(request));
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Branch created successfully", created));
    }

    @GetMapping("/{branchId}")
    @PreAuthorize("@authz.hasCompanyPermission('BRANCH_VIEW') and @authz.canAccessBranch(#branchId)")
    @Operation(summary = "Retrieve an authorized branch")
    public ResponseEntity<ApiResponse<BranchView>> getBranch(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID branchId
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Branch retrieved successfully",
                organizationService.getBranch(principal, branchId)
        ));
    }

    @PatchMapping("/{branchId}")
    @PreAuthorize("@authz.hasCompanyPermission('BRANCH_MANAGE') and @authz.canAccessBranch(#branchId)")
    @Operation(summary = "Update an authorized branch")
    public ResponseEntity<ApiResponse<BranchView>> updateBranch(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID branchId,
            @Valid @RequestBody UpdateBranchCommand command,
            HttpServletRequest request
    ) {
        BranchView updated = organizationService.updateBranch(
                principal, branchId, command, HttpRequestMetadata.clientIp(request)
        );
        return ResponseEntity.ok(ApiResponse.ok("Branch updated successfully", updated));
    }

    @PostMapping("/{branchId}/activate")
    @PreAuthorize("@authz.hasCompanyPermission('BRANCH_MANAGE') and @authz.canAccessBranch(#branchId)")
    @Operation(summary = "Activate an authorized branch")
    public ResponseEntity<ApiResponse<BranchView>> activateBranch(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID branchId,
            HttpServletRequest request
    ) {
        BranchView updated = organizationService.updateBranch(
                principal,
                branchId,
                new UpdateBranchCommand(null, null, null, "ACTIVE"),
                HttpRequestMetadata.clientIp(request)
        );
        return ResponseEntity.ok(ApiResponse.ok("Branch activated successfully", updated));
    }

    @PostMapping("/{branchId}/deactivate")
    @PreAuthorize("@authz.hasCompanyPermission('BRANCH_MANAGE') and @authz.canAccessBranch(#branchId)")
    @Operation(summary = "Deactivate an authorized branch once it has no active warehouses")
    public ResponseEntity<ApiResponse<BranchView>> deactivateBranch(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID branchId,
            HttpServletRequest request
    ) {
        BranchView updated = organizationService.updateBranch(
                principal,
                branchId,
                new UpdateBranchCommand(null, null, null, "INACTIVE"),
                HttpRequestMetadata.clientIp(request)
        );
        return ResponseEntity.ok(ApiResponse.ok("Branch deactivated successfully", updated));
    }
}

