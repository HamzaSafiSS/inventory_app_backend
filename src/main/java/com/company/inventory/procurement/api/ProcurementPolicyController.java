package com.company.inventory.procurement.api;

import com.company.inventory.common.api.ApiPaths;
import com.company.inventory.common.api.ApiResponse;
import com.company.inventory.common.application.security.AuthenticatedPrincipal;
import com.company.inventory.common.config.OpenApiConfig;
import com.company.inventory.common.web.HttpRequestMetadata;
import com.company.inventory.procurement.application.ProcurementPolicyService;
import com.company.inventory.procurement.application.ProcurementPolicyService.ProcurementPolicyView;
import com.company.inventory.procurement.application.ProcurementPolicyService.UpdateProcurementPolicyCommand;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping(ApiPaths.PROCUREMENT_POLICY_BASE)
@Tag(name = "Procurement Policy", description = "Company-level procurement approval and segregation-of-duties rules")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME)
public class ProcurementPolicyController {

    private final ProcurementPolicyService policyService;

    public ProcurementPolicyController(ProcurementPolicyService policyService) {
        this.policyService = policyService;
    }

    @GetMapping
    @PreAuthorize("@authz.hasAnyCompanyPermission('PURCHASE_ORDER_VIEW', 'COMPANY_SETTINGS_MANAGE')")
    @Operation(summary = "Retrieve the active company's procurement approval policy")
    public ResponseEntity<ApiResponse<ProcurementPolicyView>> getPolicy(
            @AuthenticationPrincipal AuthenticatedPrincipal principal
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Procurement policy retrieved successfully",
                policyService.getPolicy(principal)
        ));
    }

    @PutMapping
    @PreAuthorize("@authz.hasCompanyPermission('COMPANY_SETTINGS_MANAGE')")
    @Operation(summary = "Update company procurement approval requirements and auto-approval threshold")
    public ResponseEntity<ApiResponse<ProcurementPolicyView>> updatePolicy(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @Valid @RequestBody UpdateProcurementPolicyCommand command,
            HttpServletRequest request
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Procurement policy updated successfully",
                policyService.updatePolicy(principal, command, HttpRequestMetadata.clientIp(request))
        ));
    }
}

