package com.company.inventory.organization.api;

import com.company.inventory.common.api.ApiPaths;
import com.company.inventory.common.api.ApiResponse;
import com.company.inventory.common.application.security.AuthenticatedPrincipal;
import com.company.inventory.common.config.OpenApiConfig;
import com.company.inventory.common.web.HttpRequestMetadata;
import com.company.inventory.organization.application.CreateLocationAssignmentCommand;
import com.company.inventory.organization.application.LocationAssignmentView;
import com.company.inventory.organization.application.OrganizationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Location assignment endpoints controlling branch/warehouse authorization scope (Phase 2.5 Section 7.3).
 */
@RestController
@RequestMapping(ApiPaths.LOCATIONS_BASE + "/assignments")
@Tag(name = "Location Assignments", description = "Assign and revoke branch/warehouse access scopes for memberships")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME)
public class LocationAssignmentController {

    private final OrganizationService organizationService;

    public LocationAssignmentController(OrganizationService organizationService) {
        this.organizationService = organizationService;
    }

    @GetMapping
    @PreAuthorize("@authz.hasCompanyPermission('LOCATION_ASSIGNMENT_VIEW')")
    @Operation(summary = "List branch/warehouse assignments within authorized company scope")
    public ResponseEntity<ApiResponse<List<LocationAssignmentView>>> listAssignments(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @RequestParam(required = false) UUID membershipId
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Location assignments retrieved successfully",
                organizationService.listLocationAssignments(principal, membershipId)
        ));
    }

    @PostMapping
    @PreAuthorize("@authz.hasCompanyPermission('LOCATION_ASSIGNMENT_MANAGE')")
    @Operation(summary = "Assign a branch or warehouse scope to a company membership")
    public ResponseEntity<ApiResponse<LocationAssignmentView>> createAssignment(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @Valid @RequestBody CreateLocationAssignmentCommand command,
            HttpServletRequest request
    ) {
        LocationAssignmentView created = organizationService.createLocationAssignment(
                principal, command, HttpRequestMetadata.clientIp(request)
        );
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Location assignment created successfully", created));
    }

    @DeleteMapping("/{assignmentId}")
    @PreAuthorize("@authz.hasCompanyPermission('LOCATION_ASSIGNMENT_MANAGE')")
    @Operation(summary = "Remove a location scope assignment from a company membership")
    public ResponseEntity<ApiResponse<Void>> deleteAssignment(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID assignmentId,
            HttpServletRequest request
    ) {
        organizationService.deleteLocationAssignment(principal, assignmentId, HttpRequestMetadata.clientIp(request));
        return ResponseEntity.ok(ApiResponse.ok("Location assignment removed successfully", null));
    }
}

