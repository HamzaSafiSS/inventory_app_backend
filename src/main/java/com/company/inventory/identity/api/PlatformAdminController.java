package com.company.inventory.identity.api;

import com.company.inventory.common.api.ApiPaths;
import com.company.inventory.common.api.ApiResponse;
import com.company.inventory.common.api.PageableFactory;
import com.company.inventory.common.api.PagedResponse;
import com.company.inventory.common.application.security.AuthenticatedPrincipal;
import com.company.inventory.common.config.AppProperties;
import com.company.inventory.common.config.OpenApiConfig;
import com.company.inventory.common.web.HttpRequestMetadata;
import com.company.inventory.identity.application.PlatformAdminService;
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
import org.springframework.web.bind.annotation.DeleteMapping;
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
 * Super Administrator platform user management and justified company support access endpoints.
 */
@RestController
@RequestMapping(ApiPaths.PLATFORM_BASE)
@Tag(name = "Platform Administration", description = "Super Administrator privileged platform operations")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME)
public class PlatformAdminController {

    private static final Map<String, String> ALLOWED_USER_SORT_FIELDS = Map.of(
            "createdAt", "createdAt",
            "email", "email",
            "fullName", "fullName",
            "accountStatus", "accountStatus"
    );

    private final PlatformAdminService platformAdminService;
    private final AppProperties appProperties;

    public PlatformAdminController(PlatformAdminService platformAdminService, AppProperties appProperties) {
        this.platformAdminService = platformAdminService;
        this.appProperties = appProperties;
    }

    @GetMapping("/users")
    @PreAuthorize("@authz.hasPlatformPermission('PLATFORM_USER_VIEW')")
    @Operation(summary = "List global platform user accounts")
    public ResponseEntity<ApiResponse<PagedResponse<PlatformAdminService.PlatformUserView>>> listUsers(
            @RequestParam(required = false) String search,
            @RequestParam(required = false) String status,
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
                ALLOWED_USER_SORT_FIELDS,
                Sort.by(Sort.Direction.DESC, "createdAt")
        );
        return ResponseEntity.ok(ApiResponse.ok(
                "Platform users retrieved successfully",
                platformAdminService.listPlatformUsers(search, status, pageable)
        ));
    }

    @PatchMapping("/users/{userId}/status")
    @PreAuthorize("@authz.hasPlatformPermission('PLATFORM_USER_MANAGE')")
    @Operation(summary = "Activate, suspend, or disable a platform user account")
    public ResponseEntity<ApiResponse<PlatformAdminService.PlatformUserView>> updateUserStatus(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID userId,
            @Valid @RequestBody PlatformAdminService.UpdateUserStatusCommand command,
            HttpServletRequest request
    ) {
        PlatformAdminService.PlatformUserView updated = platformAdminService.updateUserStatus(
                principal, userId, command, HttpRequestMetadata.clientIp(request)
        );
        return ResponseEntity.ok(ApiResponse.ok("User account status updated successfully", updated));
    }

    @PostMapping("/companies/{companyId}/support-access")
    @PreAuthorize("@authz.hasPlatformPermission('PLATFORM_SUPPORT_ACCESS')")
    @Operation(summary = "Request time-limited justified support access to a company (requires password re-verification)")
    public ResponseEntity<ApiResponse<PlatformAdminService.SupportAccessGrantView>> requestSupportAccess(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID companyId,
            @Valid @RequestBody PlatformAdminService.RequestSupportAccessCommand command,
            HttpServletRequest request
    ) {
        PlatformAdminService.SupportAccessGrantView grant = platformAdminService.requestCompanySupportAccess(
                principal, companyId, command, HttpRequestMetadata.clientIp(request)
        );
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Support access grant issued and audited", grant));
    }

    @DeleteMapping("/support-access/{grantId}")
    @PreAuthorize("@authz.hasPlatformPermission('PLATFORM_SUPPORT_ACCESS')")
    @Operation(summary = "Revoke an active Super Administrator support access grant")
    public ResponseEntity<ApiResponse<Void>> revokeSupportAccess(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID grantId,
            HttpServletRequest request
    ) {
        platformAdminService.revokeCompanySupportAccess(principal, grantId, HttpRequestMetadata.clientIp(request));
        return ResponseEntity.ok(ApiResponse.ok("Support access grant revoked", null));
    }

    @GetMapping("/companies/{companyId}/overview")
    @PreAuthorize("@authz.hasPlatformPermission('PLATFORM_SUPPORT_ACCESS')")
    @Operation(summary = "View justified operational overview for a company (requires active support grant)")
    public ResponseEntity<ApiResponse<PlatformAdminService.PlatformCompanyOverviewView>> getCompanyOverview(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID companyId,
            HttpServletRequest request
    ) {
        PlatformAdminService.PlatformCompanyOverviewView overview = platformAdminService.getJustifiedCompanyOverview(
                principal, companyId, HttpRequestMetadata.clientIp(request)
        );
        return ResponseEntity.ok(ApiResponse.ok("Company overview retrieved under audited support grant", overview));
    }
}

