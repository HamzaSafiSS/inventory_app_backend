package com.company.inventory.customer.api;

import com.company.inventory.common.api.ApiPaths;
import com.company.inventory.common.api.ApiResponse;
import com.company.inventory.common.api.PageableFactory;
import com.company.inventory.common.api.PagedResponse;
import com.company.inventory.common.application.security.AuthenticatedPrincipal;
import com.company.inventory.common.config.AppProperties;
import com.company.inventory.common.config.OpenApiConfig;
import com.company.inventory.common.web.HttpRequestMetadata;
import com.company.inventory.customer.application.CustomerAdminService;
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
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.UUID;

/**
 * Internal company customer management and portal account linking endpoints (Phase 2.5 Section 7.13).
 */
@RestController
@RequestMapping(ApiPaths.BASE_V1 + "/customers")
@Tag(name = "Company Customers", description = "Company-scoped customer records and portal links")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME)
public class CustomerController {

    private static final Map<String, String> ALLOWED_SORT_FIELDS = Map.of(
            "customerName", "customerName",
            "createdAt", "createdAt",
            "status", "status"
    );

    private final CustomerAdminService customerAdminService;
    private final AppProperties appProperties;

    public CustomerController(CustomerAdminService customerAdminService, AppProperties appProperties) {
        this.customerAdminService = customerAdminService;
        this.appProperties = appProperties;
    }

    @GetMapping
    @PreAuthorize("@authz.hasCompanyPermission('CUSTOMER_VIEW')")
    @Operation(summary = "List customers belonging to the active company")
    public ResponseEntity<ApiResponse<PagedResponse<CustomerAdminService.CustomerView>>> listCustomers(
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
                Sort.by(Sort.Direction.ASC, "customerName")
        );
        return ResponseEntity.ok(ApiResponse.ok(
                "Customers retrieved successfully",
                customerAdminService.listCompanyCustomers(principal, pageable)
        ));
    }

    @PostMapping
    @PreAuthorize("@authz.hasCompanyPermission('CUSTOMER_MANAGE')")
    @Operation(summary = "Create a customer record in the active company")
    public ResponseEntity<ApiResponse<CustomerAdminService.CustomerView>> createCustomer(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @Valid @RequestBody CustomerAdminService.CreateCustomerCommand command,
            HttpServletRequest request
    ) {
        CustomerAdminService.CustomerView created = customerAdminService.createCompanyCustomer(
                principal, command, HttpRequestMetadata.clientIp(request)
        );
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Customer created successfully", created));
    }

    @GetMapping("/{customerId}")
    @PreAuthorize("@authz.hasCompanyPermission('CUSTOMER_VIEW')")
    @Operation(summary = "Retrieve a company customer record")
    public ResponseEntity<ApiResponse<CustomerAdminService.CustomerView>> getCustomer(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID customerId
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Customer retrieved successfully",
                customerAdminService.getCompanyCustomer(principal, customerId)
        ));
    }

    @PostMapping("/{customerId}/portal-links")
    @PreAuthorize("@authz.hasCompanyPermission('CUSTOMER_MANAGE')")
    @Operation(summary = "Link a customer portal account to a company customer record")
    public ResponseEntity<ApiResponse<CustomerAdminService.CustomerPortalLinkView>> linkPortalAccount(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID customerId,
            @Valid @RequestBody CustomerAdminService.LinkPortalAccountCommand command,
            HttpServletRequest request
    ) {
        CustomerAdminService.CustomerPortalLinkView link = customerAdminService.linkPortalAccountToCustomer(
                principal, customerId, command, HttpRequestMetadata.clientIp(request)
        );
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Customer portal account linked successfully", link));
    }
}

