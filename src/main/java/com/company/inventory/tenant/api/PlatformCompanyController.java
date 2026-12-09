package com.company.inventory.tenant.api;

import com.company.inventory.common.api.ApiPaths;
import com.company.inventory.common.api.ApiResponse;
import com.company.inventory.common.api.PageableFactory;
import com.company.inventory.common.api.PagedResponse;
import com.company.inventory.common.application.security.AuthenticatedPrincipal;
import com.company.inventory.common.config.AppProperties;
import com.company.inventory.common.config.OpenApiConfig;
import com.company.inventory.common.web.HttpRequestMetadata;
import com.company.inventory.tenant.application.CompanyManagementPort;
import com.company.inventory.tenant.application.CompanyView;
import com.company.inventory.tenant.application.CreateCompanyCommand;
import com.company.inventory.tenant.application.UpdateCompanyCommand;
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
 * Super Administrator platform-level tenant company endpoints (Phase 2.5 Section 7.2).
 */
@RestController
@RequestMapping(ApiPaths.PLATFORM_BASE + "/companies")
@Tag(name = "Platform Companies", description = "Super Administrator tenant company onboarding and lifecycle management")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME)
public class PlatformCompanyController {

    private static final Map<String, String> ALLOWED_SORT_FIELDS = Map.of(
            "companyName", "companyName",
            "companyCode", "companyCode",
            "createdAt", "createdAt",
            "status", "status"
    );

    private final CompanyManagementPort companyManagementPort;
    private final AppProperties appProperties;

    public PlatformCompanyController(CompanyManagementPort companyManagementPort, AppProperties appProperties) {
        this.companyManagementPort = companyManagementPort;
        this.appProperties = appProperties;
    }

    @GetMapping
    @PreAuthorize("@authz.hasPlatformPermission('PLATFORM_COMPANY_VIEW')")
    @Operation(summary = "List companies across the platform")
    public ResponseEntity<ApiResponse<PagedResponse<CompanyView>>> listCompanies(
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
                ALLOWED_SORT_FIELDS,
                Sort.by(Sort.Direction.DESC, "createdAt")
        );
        return ResponseEntity.ok(ApiResponse.ok(
                "Companies retrieved successfully",
                companyManagementPort.listCompanies(search, status, pageable)
        ));
    }

    @PostMapping
    @PreAuthorize("@authz.hasPlatformPermission('PLATFORM_COMPANY_CREATE')")
    @Operation(summary = "Create a new tenant company")
    public ResponseEntity<ApiResponse<CompanyView>> createCompany(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @Valid @RequestBody CreateCompanyCommand command,
            HttpServletRequest request
    ) {
        CompanyView created = companyManagementPort.createCompany(
                command,
                principal.principalId(),
                HttpRequestMetadata.clientIp(request)
        );
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Company created successfully", created));
    }

    @GetMapping("/{companyId}")
    @PreAuthorize("@authz.hasPlatformPermission('PLATFORM_COMPANY_VIEW')")
    @Operation(summary = "Retrieve a company profile")
    public ResponseEntity<ApiResponse<CompanyView>> getCompany(@PathVariable UUID companyId) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Company retrieved successfully",
                companyManagementPort.getCompany(companyId)
        ));
    }

    @PatchMapping("/{companyId}")
    @PreAuthorize("@authz.hasPlatformPermission('PLATFORM_COMPANY_UPDATE')")
    @Operation(summary = "Update a company profile or status")
    public ResponseEntity<ApiResponse<CompanyView>> updateCompany(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID companyId,
            @Valid @RequestBody UpdateCompanyCommand command,
            HttpServletRequest request
    ) {
        CompanyView updated = companyManagementPort.updateCompany(
                companyId,
                command,
                principal.principalId(),
                HttpRequestMetadata.clientIp(request)
        );
        return ResponseEntity.ok(ApiResponse.ok("Company updated successfully", updated));
    }

    @PostMapping("/{companyId}/activate")
    @PreAuthorize("@authz.hasPlatformPermission('PLATFORM_COMPANY_UPDATE')")
    @Operation(summary = "Activate a company for platform operations")
    public ResponseEntity<ApiResponse<CompanyView>> activateCompany(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID companyId,
            HttpServletRequest request
    ) {
        CompanyView updated = companyManagementPort.updateCompany(
                companyId,
                new UpdateCompanyCommand(null, null, null, null, null, null, null, "ACTIVE"),
                principal.principalId(),
                HttpRequestMetadata.clientIp(request)
        );
        return ResponseEntity.ok(ApiResponse.ok("Company activated successfully", updated));
    }

    @PostMapping("/{companyId}/deactivate")
    @PreAuthorize("@authz.hasPlatformPermission('PLATFORM_COMPANY_UPDATE')")
    @Operation(summary = "Deactivate a company while preserving historical business records")
    public ResponseEntity<ApiResponse<CompanyView>> deactivateCompany(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID companyId,
            HttpServletRequest request
    ) {
        CompanyView updated = companyManagementPort.updateCompany(
                companyId,
                new UpdateCompanyCommand(null, null, null, null, null, null, null, "INACTIVE"),
                principal.principalId(),
                HttpRequestMetadata.clientIp(request)
        );
        return ResponseEntity.ok(ApiResponse.ok("Company deactivated successfully", updated));
    }
}

