package com.company.inventory.tenant.api;

import com.company.inventory.common.api.ApiPaths;
import com.company.inventory.common.api.ApiResponse;
import com.company.inventory.common.application.security.AuthenticatedPrincipal;
import com.company.inventory.common.config.OpenApiConfig;
import com.company.inventory.common.web.HttpRequestMetadata;
import com.company.inventory.tenant.application.CompanyManagementPort;
import com.company.inventory.tenant.application.CompanyTenantService;
import com.company.inventory.tenant.application.CompanyTenantService.CompanyInventoryPolicyView;
import com.company.inventory.tenant.application.CompanyTenantService.CompanySettingView;
import com.company.inventory.tenant.application.CompanyTenantService.UpdateCurrentCompanyProfileCommand;
import com.company.inventory.tenant.application.CompanyTenantService.UpdateInventoryPolicyCommand;
import com.company.inventory.tenant.application.CompanyTenantService.UpsertCompanySettingCommand;
import com.company.inventory.tenant.application.CompanyView;
import com.company.inventory.tenant.application.CreateCompanyCommand;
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
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping(ApiPaths.COMPANIES_BASE)
@Tag(name = "Company Tenant Management", description = "Active company profile, operational settings, and inventory policies")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME)
public class CompanySelfController {

    private final CompanyTenantService companyTenantService;
    private final CompanyManagementPort companyManagementPort;

    public CompanySelfController(
            CompanyTenantService companyTenantService,
            CompanyManagementPort companyManagementPort
    ) {
        this.companyTenantService = companyTenantService;
        this.companyManagementPort = companyManagementPort;
    }

    @PostMapping
    @PreAuthorize("@authz.isRegisteredCompanyOwner()")
    @Operation(summary = "Create a new company as an authenticated Company Owner")
    public ResponseEntity<ApiResponse<CompanyView>> createCompany(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @Valid @RequestBody CreateCompanyCommand command,
            HttpServletRequest request
    ) {
        CompanyView created = companyManagementPort.createCompanyForOwner(
                command,
                principal.principalId(),
                HttpRequestMetadata.clientIp(request)
        );
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Company created successfully", created));
    }

    @GetMapping("/current")
    @PreAuthorize("@authz.hasCompanyPermission('COMPANY_VIEW')")
    @Operation(summary = "Retrieve the active company's profile details")
    public ResponseEntity<ApiResponse<CompanyView>> getCurrentCompany(
            @AuthenticationPrincipal AuthenticatedPrincipal principal
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Company profile retrieved successfully",
                companyTenantService.getCurrentCompany(principal)
        ));
    }

    @PatchMapping("/current")
    @PreAuthorize("@authz.hasCompanyPermission('COMPANY_SETTINGS_MANAGE')")
    @Operation(summary = "Update the active company's profile information")
    public ResponseEntity<ApiResponse<CompanyView>> updateCurrentCompany(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @Valid @RequestBody UpdateCurrentCompanyProfileCommand command,
            HttpServletRequest request
    ) {
        CompanyView updated = companyTenantService.updateCurrentCompanyProfile(
                principal,
                command,
                HttpRequestMetadata.clientIp(request)
        );
        return ResponseEntity.ok(ApiResponse.ok("Company profile updated successfully", updated));
    }

    @GetMapping("/current/settings")
    @PreAuthorize("@authz.hasCompanyPermission('COMPANY_VIEW')")
    @Operation(summary = "List operational settings for the active company")
    public ResponseEntity<ApiResponse<List<CompanySettingView>>> listSettings(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @RequestParam(required = false) String category
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Company settings retrieved successfully",
                companyTenantService.listSettings(principal, category)
        ));
    }

    @PutMapping("/current/settings")
    @PreAuthorize("@authz.hasCompanyPermission('COMPANY_SETTINGS_MANAGE')")
    @Operation(summary = "Create or update an operational setting for the active company")
    public ResponseEntity<ApiResponse<CompanySettingView>> upsertSetting(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @Valid @RequestBody UpsertCompanySettingCommand command,
            HttpServletRequest request
    ) {
        CompanySettingView saved = companyTenantService.upsertSetting(
                principal,
                command,
                HttpRequestMetadata.clientIp(request)
        );
        return ResponseEntity.ok(ApiResponse.ok("Company setting saved successfully", saved));
    }

    @DeleteMapping("/current/settings/{category}/{key}")
    @PreAuthorize("@authz.hasCompanyPermission('COMPANY_SETTINGS_MANAGE')")
    @Operation(summary = "Delete an operational setting for the active company")
    public ResponseEntity<ApiResponse<Void>> deleteSetting(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable String category,
            @PathVariable String key,
            HttpServletRequest request
    ) {
        companyTenantService.deleteSetting(
                principal,
                category,
                key,
                HttpRequestMetadata.clientIp(request)
        );
        return ResponseEntity.ok(ApiResponse.ok("Company setting deleted successfully", null));
    }

    @GetMapping("/current/inventory-policy")
    @PreAuthorize("@authz.hasCompanyPermission('COMPANY_VIEW')")
    @Operation(summary = "Retrieve the active company's inventory reservation policy")
    public ResponseEntity<ApiResponse<CompanyInventoryPolicyView>> getInventoryPolicy(
            @AuthenticationPrincipal AuthenticatedPrincipal principal
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Company inventory policy retrieved successfully",
                companyTenantService.getInventoryPolicy(principal)
        ));
    }

    @PutMapping("/current/inventory-policy")
    @PreAuthorize("@authz.hasCompanyPermission('COMPANY_SETTINGS_MANAGE')")
    @Operation(summary = "Create or update the active company's inventory reservation policy")
    public ResponseEntity<ApiResponse<CompanyInventoryPolicyView>> updateInventoryPolicy(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @Valid @RequestBody UpdateInventoryPolicyCommand command,
            HttpServletRequest request
    ) {
        CompanyInventoryPolicyView updated = companyTenantService.updateInventoryPolicy(
                principal,
                command,
                HttpRequestMetadata.clientIp(request)
        );
        return ResponseEntity.ok(ApiResponse.ok("Company inventory policy updated successfully", updated));
    }
}

