package com.company.inventory.tenant.api;

import com.company.inventory.common.api.ApiPaths;
import com.company.inventory.common.api.ApiResponse;
import com.company.inventory.common.api.PageableFactory;
import com.company.inventory.common.api.PagedResponse;
import com.company.inventory.common.application.security.AuthenticatedPrincipal;
import com.company.inventory.common.config.AppProperties;
import com.company.inventory.common.config.OpenApiConfig;
import com.company.inventory.common.exception.ForbiddenException;
import com.company.inventory.common.web.HttpRequestMetadata;
import com.company.inventory.tenant.application.CompanyMembershipView;
import com.company.inventory.tenant.application.MembershipService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Company-level membership activation, deactivation, and role assignment endpoints.
 */
@RestController
@RequestMapping(ApiPaths.MEMBERSHIPS_BASE)
@Tag(name = "Company Memberships", description = "Manage company memberships and membership role assignments")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME)
public class CompanyMembershipController {

    private static final Map<String, String> ALLOWED_SORT_FIELDS = Map.of(
            "createdAt", "createdAt",
            "joinedAt", "joinedAt",
            "status", "status"
    );

    private final MembershipService membershipService;
    private final AppProperties appProperties;

    public CompanyMembershipController(MembershipService membershipService, AppProperties appProperties) {
        this.membershipService = membershipService;
        this.appProperties = appProperties;
    }

    @GetMapping("/company")
    @PreAuthorize("@authz.hasCompanyPermission('USER_VIEW')")
    @Operation(summary = "List memberships within the active company")
    public ResponseEntity<ApiResponse<PagedResponse<CompanyMembershipView>>> listCompanyMemberships(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size,
            @RequestParam(required = false) String sort
    ) {
        UUID companyId = requireActiveCompanyId(principal);
        Pageable pageable = PageableFactory.build(
                page,
                size,
                sort,
                appProperties.pagination().defaultSize(),
                appProperties.pagination().maxSize(),
                ALLOWED_SORT_FIELDS,
                Sort.by(Sort.Direction.ASC, "createdAt")
        );
        return ResponseEntity.ok(ApiResponse.ok(
                "Company memberships retrieved successfully",
                membershipService.listVisibleCompanyMemberships(companyId, principal.roles(), pageable)
        ));
    }

    @PostMapping("/{membershipId}/activate")
    @PreAuthorize("@authz.hasCompanyPermission('USER_MANAGE')")
    @Operation(summary = "Activate a membership in the active company")
    public ResponseEntity<ApiResponse<CompanyMembershipView>> activateMembership(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID membershipId,
            HttpServletRequest request
    ) {
        UUID companyId = requireActiveCompanyId(principal);
        CompanyMembershipView updated = membershipService.activateMembership(
                companyId,
                membershipId,
                principal.principalId(),
                principal.roles(),
                HttpRequestMetadata.clientIp(request)
        );
        return ResponseEntity.ok(ApiResponse.ok("Membership activated successfully", updated));
    }

    @PostMapping("/{membershipId}/deactivate")
    @PreAuthorize("@authz.hasCompanyPermission('USER_MANAGE')")
    @Operation(summary = "Deactivate a membership in the active company")
    public ResponseEntity<ApiResponse<CompanyMembershipView>> deactivateMembership(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID membershipId,
            HttpServletRequest request
    ) {
        UUID companyId = requireActiveCompanyId(principal);
        CompanyMembershipView updated = membershipService.deactivateMembership(
                companyId,
                membershipId,
                principal.principalId(),
                principal.roles(),
                HttpRequestMetadata.clientIp(request)
        );
        return ResponseEntity.ok(ApiResponse.ok("Membership deactivated successfully", updated));
    }

    @PutMapping("/{membershipId}/roles")
    @PreAuthorize("@authz.hasCompanyPermission('ROLE_MANAGE')")
    @Operation(summary = "Assign or replace company roles on a membership")
    public ResponseEntity<ApiResponse<CompanyMembershipView>> assignRoles(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID membershipId,
            @Valid @RequestBody AssignRolesRequest requestBody,
            HttpServletRequest request
    ) {
        UUID companyId = requireActiveCompanyId(principal);
        CompanyMembershipView updated = membershipService.replaceMembershipRoles(
                companyId,
                membershipId,
                requestBody.roleIds(),
                principal.principalId(),
                principal.roles(),
                principal.permissions(),
                HttpRequestMetadata.clientIp(request)
        );
        return ResponseEntity.ok(ApiResponse.ok("Membership roles updated successfully", updated));
    }

    public record AssignRolesRequest(@NotEmpty(message = "At least one roleId is required") Set<UUID> roleIds) {
    }

    private UUID requireActiveCompanyId(AuthenticatedPrincipal principal) {
        if (principal == null || principal.activeCompanyId() == null) {
            throw new ForbiddenException("COMPANY_CONTEXT_REQUIRED", "An active company context is required");
        }
        return principal.activeCompanyId();
    }
}

