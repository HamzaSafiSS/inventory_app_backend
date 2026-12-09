package com.company.inventory.organization.api;

import com.company.inventory.common.api.ApiPaths;
import com.company.inventory.common.api.ApiResponse;
import com.company.inventory.common.application.security.AuthenticatedPrincipal;
import com.company.inventory.organization.application.OrganizationHierarchyBranchView;
import com.company.inventory.organization.application.OrganizationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping(ApiPaths.ORGANIZATION_BASE)
@Tag(name = "Organization Hierarchy", description = "Company branch-to-warehouse hierarchy within authorized scope")
public class OrganizationController {

    private final OrganizationService organizationService;

    public OrganizationController(OrganizationService organizationService) {
        this.organizationService = organizationService;
    }

    @GetMapping("/hierarchy")
    @PreAuthorize("@authz.hasAnyCompanyPermission('BRANCH_VIEW', 'WAREHOUSE_VIEW', 'COMPANY_VIEW')")
    @Operation(summary = "Retrieve authorized branch-to-warehouse hierarchy for the active company")
    public ResponseEntity<ApiResponse<List<OrganizationHierarchyBranchView>>> getHierarchy(
            @AuthenticationPrincipal AuthenticatedPrincipal principal
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Organization hierarchy retrieved successfully",
                organizationService.getHierarchy(principal)
        ));
    }
}

