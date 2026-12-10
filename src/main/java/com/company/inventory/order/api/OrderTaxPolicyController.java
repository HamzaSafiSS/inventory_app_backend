package com.company.inventory.order.api;

import com.company.inventory.common.api.ApiPaths;
import com.company.inventory.common.api.ApiResponse;
import com.company.inventory.common.application.security.AuthenticatedPrincipal;
import com.company.inventory.common.config.OpenApiConfig;
import com.company.inventory.common.web.HttpRequestMetadata;
import com.company.inventory.order.application.OrderTaxPolicyService;
import com.company.inventory.order.application.OrderTaxPolicyService.OrderTaxPolicyView;
import com.company.inventory.order.application.OrderTaxPolicyService.UpdateOrderTaxPolicyCommand;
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
@RequestMapping(ApiPaths.ORDERS_BASE + "/tax-policy")
@Tag(name = "Order Tax Policy", description = "Company-level configurable order tax rates and shipping taxability")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME)
public class OrderTaxPolicyController {

    private final OrderTaxPolicyService taxPolicyService;

    public OrderTaxPolicyController(OrderTaxPolicyService taxPolicyService) {
        this.taxPolicyService = taxPolicyService;
    }

    @GetMapping
    @PreAuthorize("@authz.hasAnyCompanyPermission('ORDER_VIEW', 'COMPANY_SETTINGS_MANAGE')")
    @Operation(summary = "Retrieve the active company's order tax policy")
    public ResponseEntity<ApiResponse<OrderTaxPolicyView>> getTaxPolicy(
            @AuthenticationPrincipal AuthenticatedPrincipal principal
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Order tax policy retrieved successfully",
                taxPolicyService.getTaxPolicy(principal)
        ));
    }

    @PutMapping
    @PreAuthorize("@authz.hasCompanyPermission('COMPANY_SETTINGS_MANAGE')")
    @Operation(summary = "Update the active company's order tax label, rate, and shipping taxability")
    public ResponseEntity<ApiResponse<OrderTaxPolicyView>> updateTaxPolicy(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @Valid @RequestBody UpdateOrderTaxPolicyCommand command,
            HttpServletRequest request
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Order tax policy updated successfully",
                taxPolicyService.updateTaxPolicy(principal, command, HttpRequestMetadata.clientIp(request))
        ));
    }
}

