package com.company.inventory.customer.api;

import com.company.inventory.common.api.ApiPaths;
import com.company.inventory.common.api.ApiResponse;
import com.company.inventory.common.application.security.AuthenticatedPrincipal;
import com.company.inventory.common.config.OpenApiConfig;
import com.company.inventory.common.web.HttpRequestMetadata;
import com.company.inventory.customer.application.CustomerPortalService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Customer Portal profile and linked-customer endpoints (strictly isolated from internal APIs).
 */
@RestController
@RequestMapping(ApiPaths.CUSTOMER_PORTAL_BASE)
@Tag(name = "Customer Portal", description = "Authenticated external customer portal endpoints")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME)
public class CustomerPortalController {

    private final CustomerPortalService customerPortalService;

    public CustomerPortalController(CustomerPortalService customerPortalService) {
        this.customerPortalService = customerPortalService;
    }

    @GetMapping("/me")
    @PreAuthorize("@authz.isCustomerPortal()")
    @Operation(summary = "Get current authenticated customer portal account and linked companies")
    public ResponseEntity<ApiResponse<CustomerPortalService.CustomerPortalProfileView>> me(
            @AuthenticationPrincipal AuthenticatedPrincipal principal
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Customer portal profile retrieved successfully",
                customerPortalService.getPortalProfile(principal)
        ));
    }

    @GetMapping("/companies")
    @PreAuthorize("@authz.isCustomerPortal()")
    @Operation(summary = "List companies linked to this customer portal account")
    public ResponseEntity<ApiResponse<List<CustomerPortalService.LinkedCompanyView>>> companies(
            @AuthenticationPrincipal AuthenticatedPrincipal principal
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Linked companies retrieved successfully",
                customerPortalService.listLinkedCompanies(principal)
        ));
    }

    @GetMapping("/customers/{customerId}")
    @PreAuthorize("@authz.isCustomerPortal()")
    @Operation(summary = "View a linked customer record owned by the authenticated portal account")
    public ResponseEntity<ApiResponse<CustomerPortalService.LinkedCustomerView>> getLinkedCustomer(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID customerId,
            HttpServletRequest request
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Linked customer retrieved successfully",
                customerPortalService.getLinkedCustomer(principal, customerId, HttpRequestMetadata.clientIp(request))
        ));
    }

    @GetMapping("/customers/{customerId}/addresses")
    @PreAuthorize("@authz.isCustomerPortal()")
    @Operation(summary = "List addresses for a linked customer record owned by the authenticated portal account")
    public ResponseEntity<ApiResponse<List<CustomerPortalService.LinkedCustomerAddressView>>> listLinkedCustomerAddresses(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID customerId,
            HttpServletRequest request
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Linked customer addresses retrieved successfully",
                customerPortalService.listLinkedCustomerAddresses(principal, customerId, HttpRequestMetadata.clientIp(request))
        ));
    }
}

