package com.company.inventory.identity.api;

import com.company.inventory.common.api.ApiPaths;
import com.company.inventory.common.api.ApiResponse;
import com.company.inventory.common.api.PageableFactory;
import com.company.inventory.common.api.PagedResponse;
import com.company.inventory.common.application.security.AuthenticatedPrincipal;
import com.company.inventory.common.config.AppProperties;
import com.company.inventory.common.config.OpenApiConfig;
import com.company.inventory.common.web.HttpRequestMetadata;
import com.company.inventory.identity.application.UserManagementService;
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
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.UUID;

/**
 * Company-scoped user management endpoints (Phase 2.5 Section 7.1).
 */
@RestController
@RequestMapping(ApiPaths.USERS_BASE)
@Tag(name = "Company Users", description = "Manage users belonging to the active company")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME)
public class UserManagementController {

    private static final Map<String, String> ALLOWED_SORT_FIELDS = Map.of(
            "createdAt", "createdAt",
            "joinedAt", "joinedAt",
            "status", "status"
    );

    private final UserManagementService userManagementService;
    private final AppProperties appProperties;

    public UserManagementController(UserManagementService userManagementService, AppProperties appProperties) {
        this.userManagementService = userManagementService;
        this.appProperties = appProperties;
    }

    @GetMapping
    @PreAuthorize("@authz.hasCompanyPermission('USER_VIEW')")
    @Operation(summary = "List users with memberships in the active company")
    public ResponseEntity<ApiResponse<PagedResponse<UserManagementService.CompanyUserView>>> listUsers(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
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
                Sort.by(Sort.Direction.ASC, "createdAt")
        );
        return ResponseEntity.ok(ApiResponse.ok(
                "Company users retrieved successfully",
                userManagementService.listCompanyUsers(principal, pageable)
        ));
    }

    @PostMapping
    @PreAuthorize("@authz.hasCompanyPermission('USER_MANAGE')")
    @Operation(summary = "Create or add an internal user inside the active company")
    public ResponseEntity<ApiResponse<UserManagementService.CompanyUserView>> createUser(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @Valid @RequestBody UserManagementService.CreateCompanyUserCommand command,
            HttpServletRequest request
    ) {
        UserManagementService.CompanyUserView created = userManagementService.createCompanyUser(
                principal, command, HttpRequestMetadata.clientIp(request)
        );
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Company user created successfully", created));
    }

    @GetMapping("/{userId}")
    @PreAuthorize("@authz.hasCompanyPermission('USER_VIEW')")
    @Operation(summary = "Get details of a user belonging to the active company")
    public ResponseEntity<ApiResponse<UserManagementService.CompanyUserView>> getUser(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID userId
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Company user retrieved successfully",
                userManagementService.getCompanyUser(principal, userId)
        ));
    }

    @PatchMapping("/{userId}")
    @PreAuthorize("@authz.hasCompanyPermission('USER_MANAGE')")
    @Operation(summary = "Update a user's profile or membership status within the active company")
    public ResponseEntity<ApiResponse<UserManagementService.CompanyUserView>> updateUser(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID userId,
            @Valid @RequestBody UserManagementService.UpdateCompanyUserCommand command,
            HttpServletRequest request
    ) {
        UserManagementService.CompanyUserView updated = userManagementService.updateCompanyUser(
                principal, userId, command, HttpRequestMetadata.clientIp(request)
        );
        return ResponseEntity.ok(ApiResponse.ok("Company user updated successfully", updated));
    }
}

