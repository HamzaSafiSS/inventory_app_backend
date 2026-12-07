package com.company.inventory.tenant.api;

import com.company.inventory.common.api.ApiPaths;
import com.company.inventory.common.api.ApiResponse;
import com.company.inventory.common.application.security.AuthenticatedPrincipal;
import com.company.inventory.common.config.OpenApiConfig;
import com.company.inventory.common.exception.ForbiddenException;
import com.company.inventory.common.web.HttpRequestMetadata;
import com.company.inventory.tenant.application.CreateRoleCommand;
import com.company.inventory.tenant.application.PermissionView;
import com.company.inventory.tenant.application.RolePermissionService;
import com.company.inventory.tenant.application.RoleView;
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
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Company-scoped role and permission catalog endpoints (Phase 2.5 Section 7.1).
 */
@RestController
@Tag(name = "Roles & Permissions", description = "Company RBAC role and permission management")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME)
public class RolePermissionController {

    private final RolePermissionService rolePermissionService;

    public RolePermissionController(RolePermissionService rolePermissionService) {
        this.rolePermissionService = rolePermissionService;
    }

    @GetMapping(ApiPaths.ROLES_BASE)
    @PreAuthorize("@authz.hasCompanyPermission('ROLE_VIEW')")
    @Operation(summary = "List company-accessible roles")
    public ResponseEntity<ApiResponse<List<RoleView>>> listRoles(
            @AuthenticationPrincipal AuthenticatedPrincipal principal
    ) {
        UUID companyId = requireActiveCompanyId(principal);
        return ResponseEntity.ok(ApiResponse.ok(
                "Roles retrieved successfully",
                rolePermissionService.listAccessibleCompanyRoles(companyId)
        ));
    }

    @PostMapping(ApiPaths.ROLES_BASE)
    @PreAuthorize("@authz.hasCompanyPermission('ROLE_MANAGE')")
    @Operation(summary = "Create a custom role inside the active company")
    public ResponseEntity<ApiResponse<RoleView>> createRole(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @Valid @RequestBody CreateRoleCommand command,
            HttpServletRequest request
    ) {
        UUID companyId = requireActiveCompanyId(principal);
        RoleView created = rolePermissionService.createCompanyRole(
                companyId,
                command,
                principal.principalId(),
                principal.permissions(),
                HttpRequestMetadata.clientIp(request)
        );
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Role created successfully", created));
    }

    @GetMapping(ApiPaths.PERMISSIONS_BASE)
    @PreAuthorize("@authz.hasAnyCompanyPermission('PERMISSION_VIEW', 'ROLE_VIEW')")
    @Operation(summary = "List company-level permission catalog")
    public ResponseEntity<ApiResponse<List<PermissionView>>> listCompanyPermissions() {
        return ResponseEntity.ok(ApiResponse.ok(
                "Permissions retrieved successfully",
                rolePermissionService.listCompanyPermissions()
        ));
    }

    @GetMapping(ApiPaths.PLATFORM_BASE + "/permissions")
    @PreAuthorize("@authz.hasPlatformPermission('PLATFORM_CONFIG_MANAGE')")
    @Operation(summary = "List full platform and company permission catalog (Super Administrator)")
    public ResponseEntity<ApiResponse<List<PermissionView>>> listPlatformPermissions() {
        return ResponseEntity.ok(ApiResponse.ok(
                "Platform permissions retrieved successfully",
                rolePermissionService.listAllPermissionsForPlatform()
        ));
    }

    private UUID requireActiveCompanyId(AuthenticatedPrincipal principal) {
        if (principal == null || principal.activeCompanyId() == null) {
            throw new ForbiddenException("COMPANY_CONTEXT_REQUIRED", "An active company context is required");
        }
        return principal.activeCompanyId();
    }
}

