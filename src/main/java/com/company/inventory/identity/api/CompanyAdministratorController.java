package com.company.inventory.identity.api;

import com.company.inventory.common.api.ApiPaths;
import com.company.inventory.common.api.ApiResponse;
import com.company.inventory.common.application.security.AuthenticatedPrincipal;
import com.company.inventory.common.config.OpenApiConfig;
import com.company.inventory.common.web.HttpRequestMetadata;
import com.company.inventory.identity.application.UserManagementService;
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
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Company Owner endpoints for creating and assigning Company Administrators to existing companies.
 */
@RestController
@RequestMapping(ApiPaths.COMPANIES_BASE)
@Tag(name = "Company Administrators", description = "Company Owner endpoints to create and assign Company Administrators")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME)
public class CompanyAdministratorController {

    private final UserManagementService userManagementService;

    public CompanyAdministratorController(UserManagementService userManagementService) {
        this.userManagementService = userManagementService;
    }

    @GetMapping("/{companyId}/administrators")
    @PreAuthorize("@authz.isRegisteredCompanyOwner()")
    @Operation(summary = "List Company Administrators assigned to an existing company owned by the caller")
    public ResponseEntity<ApiResponse<List<UserManagementService.CompanyUserView>>> listCompanyAdministrators(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID companyId
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Company administrators retrieved successfully",
                userManagementService.listCompanyAdministrators(principal, companyId)
        ));
    }

    @PostMapping("/{companyId}/administrators")
    @PreAuthorize("@authz.isRegisteredCompanyOwner()")
    @Operation(summary = "Create and assign a Company Administrator to an existing company owned by the caller")
    public ResponseEntity<ApiResponse<UserManagementService.CompanyUserView>> createCompanyAdministrator(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID companyId,
            @Valid @RequestBody UserManagementService.CreateCompanyAdministratorCommand command,
            HttpServletRequest request
    ) {
        UserManagementService.CompanyUserView created = userManagementService.createCompanyAdministrator(
                principal,
                companyId,
                command,
                HttpRequestMetadata.clientIp(request)
        );
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Company administrator created and assigned successfully", created));
    }
}

