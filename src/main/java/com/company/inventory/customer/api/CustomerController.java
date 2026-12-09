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
import com.company.inventory.customer.application.CustomerAdminService.CreateCustomerAddressCommand;
import com.company.inventory.customer.application.CustomerAdminService.CreateCustomerCommand;
import com.company.inventory.customer.application.CustomerAdminService.CreateCustomerContactCommand;
import com.company.inventory.customer.application.CustomerAdminService.CustomerAddressView;
import com.company.inventory.customer.application.CustomerAdminService.CustomerContactView;
import com.company.inventory.customer.application.CustomerAdminService.CustomerDetailView;
import com.company.inventory.customer.application.CustomerAdminService.CustomerPortalLinkView;
import com.company.inventory.customer.application.CustomerAdminService.CustomerView;
import com.company.inventory.customer.application.CustomerAdminService.LinkPortalAccountCommand;
import com.company.inventory.customer.application.CustomerAdminService.UpdateCustomerAddressCommand;
import com.company.inventory.customer.application.CustomerAdminService.UpdateCustomerCommand;
import com.company.inventory.customer.application.CustomerAdminService.UpdateCustomerContactCommand;
import com.company.inventory.customer.application.CustomerFilterCriteria;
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

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Internal company customer management, addresses, contacts, and portal account linking endpoints.
 */
@RestController
@RequestMapping(ApiPaths.CUSTOMERS_BASE)
@Tag(name = "Company Customers", description = "Company-scoped customer records, addresses, contacts, and portal links")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME)
public class CustomerController {

    private static final Map<String, String> ALLOWED_SORT_FIELDS = Map.of(
            "customerName", "customerName",
            "customerType", "customerType",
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
    @Operation(summary = "List and filter customers belonging to the active company")
    public ResponseEntity<ApiResponse<PagedResponse<CustomerView>>> listCustomers(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            CustomerFilterCriteria criteria,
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
                customerAdminService.listCompanyCustomers(
                        principal,
                        criteria != null ? criteria : new CustomerFilterCriteria(),
                        pageable
                )
        ));
    }

    @PostMapping
    @PreAuthorize("@authz.hasCompanyPermission('CUSTOMER_MANAGE')")
    @Operation(summary = "Create a customer record in the active company")
    public ResponseEntity<ApiResponse<CustomerView>> createCustomer(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @Valid @RequestBody CreateCustomerCommand command,
            HttpServletRequest request
    ) {
        CustomerView created = customerAdminService.createCompanyCustomer(
                principal, command, HttpRequestMetadata.clientIp(request)
        );
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Customer created successfully", created));
    }

    @GetMapping("/{customerId}")
    @PreAuthorize("@authz.hasCompanyPermission('CUSTOMER_VIEW')")
    @Operation(summary = "Retrieve a company customer record")
    public ResponseEntity<ApiResponse<CustomerView>> getCustomer(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID customerId
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Customer retrieved successfully",
                customerAdminService.getCompanyCustomer(principal, customerId)
        ));
    }

    @GetMapping("/{customerId}/details")
    @PreAuthorize("@authz.hasCompanyPermission('CUSTOMER_VIEW')")
    @Operation(summary = "Retrieve a company customer record with addresses and contacts")
    public ResponseEntity<ApiResponse<CustomerDetailView>> getCustomerDetail(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID customerId
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Customer details retrieved successfully",
                customerAdminService.getCompanyCustomerDetail(principal, customerId)
        ));
    }

    @PatchMapping("/{customerId}")
    @PreAuthorize("@authz.hasCompanyPermission('CUSTOMER_MANAGE')")
    @Operation(summary = "Update a company customer record")
    public ResponseEntity<ApiResponse<CustomerView>> updateCustomer(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID customerId,
            @Valid @RequestBody UpdateCustomerCommand command,
            HttpServletRequest request
    ) {
        CustomerView updated = customerAdminService.updateCompanyCustomer(
                principal, customerId, command, HttpRequestMetadata.clientIp(request)
        );
        return ResponseEntity.ok(ApiResponse.ok("Customer updated successfully", updated));
    }

    @PostMapping("/{customerId}/activate")
    @PreAuthorize("@authz.hasCompanyPermission('CUSTOMER_MANAGE')")
    @Operation(summary = "Activate a company customer record")
    public ResponseEntity<ApiResponse<CustomerView>> activateCustomer(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID customerId,
            HttpServletRequest request
    ) {
        CustomerView updated = customerAdminService.updateCustomerStatus(
                principal, customerId, "ACTIVE", HttpRequestMetadata.clientIp(request)
        );
        return ResponseEntity.ok(ApiResponse.ok("Customer activated successfully", updated));
    }

    @PostMapping("/{customerId}/deactivate")
    @PreAuthorize("@authz.hasCompanyPermission('CUSTOMER_MANAGE')")
    @Operation(summary = "Deactivate a company customer record")
    public ResponseEntity<ApiResponse<CustomerView>> deactivateCustomer(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID customerId,
            HttpServletRequest request
    ) {
        CustomerView updated = customerAdminService.updateCustomerStatus(
                principal, customerId, "INACTIVE", HttpRequestMetadata.clientIp(request)
        );
        return ResponseEntity.ok(ApiResponse.ok("Customer deactivated successfully", updated));
    }

    @PostMapping("/{customerId}/suspend")
    @PreAuthorize("@authz.hasCompanyPermission('CUSTOMER_MANAGE')")
    @Operation(summary = "Suspend a company customer record")
    public ResponseEntity<ApiResponse<CustomerView>> suspendCustomer(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID customerId,
            HttpServletRequest request
    ) {
        CustomerView updated = customerAdminService.updateCustomerStatus(
                principal, customerId, "SUSPENDED", HttpRequestMetadata.clientIp(request)
        );
        return ResponseEntity.ok(ApiResponse.ok("Customer suspended successfully", updated));
    }

    @GetMapping("/{customerId}/addresses")
    @PreAuthorize("@authz.hasCompanyPermission('CUSTOMER_VIEW')")
    @Operation(summary = "List addresses for a company customer")
    public ResponseEntity<ApiResponse<List<CustomerAddressView>>> listCustomerAddresses(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID customerId
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Customer addresses retrieved successfully",
                customerAdminService.listCustomerAddresses(principal, customerId)
        ));
    }

    @PostMapping("/{customerId}/addresses")
    @PreAuthorize("@authz.hasCompanyPermission('CUSTOMER_MANAGE')")
    @Operation(summary = "Add an address for a company customer")
    public ResponseEntity<ApiResponse<CustomerAddressView>> addCustomerAddress(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID customerId,
            @Valid @RequestBody CreateCustomerAddressCommand command,
            HttpServletRequest request
    ) {
        CustomerAddressView created = customerAdminService.addCustomerAddress(
                principal, customerId, command, HttpRequestMetadata.clientIp(request)
        );
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Customer address added successfully", created));
    }

    @PatchMapping("/{customerId}/addresses/{addressId}")
    @PreAuthorize("@authz.hasCompanyPermission('CUSTOMER_MANAGE')")
    @Operation(summary = "Update a company customer's address")
    public ResponseEntity<ApiResponse<CustomerAddressView>> updateCustomerAddress(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID customerId,
            @PathVariable UUID addressId,
            @Valid @RequestBody UpdateCustomerAddressCommand command,
            HttpServletRequest request
    ) {
        CustomerAddressView updated = customerAdminService.updateCustomerAddress(
                principal, customerId, addressId, command, HttpRequestMetadata.clientIp(request)
        );
        return ResponseEntity.ok(ApiResponse.ok("Customer address updated successfully", updated));
    }

    @GetMapping("/{customerId}/contacts")
    @PreAuthorize("@authz.hasCompanyPermission('CUSTOMER_VIEW')")
    @Operation(summary = "List contacts for a company customer")
    public ResponseEntity<ApiResponse<List<CustomerContactView>>> listCustomerContacts(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID customerId
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Customer contacts retrieved successfully",
                customerAdminService.listCustomerContacts(principal, customerId)
        ));
    }

    @PostMapping("/{customerId}/contacts")
    @PreAuthorize("@authz.hasCompanyPermission('CUSTOMER_MANAGE')")
    @Operation(summary = "Add a contact for a company customer")
    public ResponseEntity<ApiResponse<CustomerContactView>> addCustomerContact(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID customerId,
            @Valid @RequestBody CreateCustomerContactCommand command,
            HttpServletRequest request
    ) {
        CustomerContactView created = customerAdminService.addCustomerContact(
                principal, customerId, command, HttpRequestMetadata.clientIp(request)
        );
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Customer contact added successfully", created));
    }

    @PatchMapping("/{customerId}/contacts/{contactId}")
    @PreAuthorize("@authz.hasCompanyPermission('CUSTOMER_MANAGE')")
    @Operation(summary = "Update a company customer's contact")
    public ResponseEntity<ApiResponse<CustomerContactView>> updateCustomerContact(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID customerId,
            @PathVariable UUID contactId,
            @Valid @RequestBody UpdateCustomerContactCommand command,
            HttpServletRequest request
    ) {
        CustomerContactView updated = customerAdminService.updateCustomerContact(
                principal, customerId, contactId, command, HttpRequestMetadata.clientIp(request)
        );
        return ResponseEntity.ok(ApiResponse.ok("Customer contact updated successfully", updated));
    }

    @PostMapping("/{customerId}/portal-links")
    @PreAuthorize("@authz.hasCompanyPermission('CUSTOMER_MANAGE')")
    @Operation(summary = "Link a customer portal account to a company customer record")
    public ResponseEntity<ApiResponse<CustomerPortalLinkView>> linkPortalAccount(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID customerId,
            @Valid @RequestBody LinkPortalAccountCommand command,
            HttpServletRequest request
    ) {
        CustomerPortalLinkView link = customerAdminService.linkPortalAccountToCustomer(
                principal, customerId, command, HttpRequestMetadata.clientIp(request)
        );
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Customer portal account linked successfully", link));
    }
}
