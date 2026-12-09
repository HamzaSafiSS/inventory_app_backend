package com.company.inventory.supplier.api;

import com.company.inventory.common.api.ApiPaths;
import com.company.inventory.common.api.ApiResponse;
import com.company.inventory.common.api.PageableFactory;
import com.company.inventory.common.api.PagedResponse;
import com.company.inventory.common.application.security.AuthenticatedPrincipal;
import com.company.inventory.common.config.AppProperties;
import com.company.inventory.common.config.OpenApiConfig;
import com.company.inventory.common.web.HttpRequestMetadata;
import com.company.inventory.supplier.application.SupplierFilterCriteria;
import com.company.inventory.supplier.application.SupplierService;
import com.company.inventory.supplier.application.SupplierService.CreateSupplierCommand;
import com.company.inventory.supplier.application.SupplierService.CreateSupplierContactCommand;
import com.company.inventory.supplier.application.SupplierService.CreateSupplierProductCommand;
import com.company.inventory.supplier.application.SupplierService.SupplierContactView;
import com.company.inventory.supplier.application.SupplierService.SupplierDetailView;
import com.company.inventory.supplier.application.SupplierService.SupplierProductView;
import com.company.inventory.supplier.application.SupplierService.SupplierView;
import com.company.inventory.supplier.application.SupplierService.UpdateSupplierCommand;
import com.company.inventory.supplier.application.SupplierService.UpdateSupplierContactCommand;
import com.company.inventory.supplier.application.SupplierService.UpdateSupplierProductCommand;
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

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping(ApiPaths.SUPPLIERS_BASE)
@Tag(name = "Suppliers", description = "Company-scoped suppliers, contacts, and supplier-to-variant product mappings")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME)
public class SupplierController {

    private static final Map<String, String> ALLOWED_SORT_FIELDS = Map.of(
            "supplierCode", "supplierCode",
            "supplierName", "supplierName",
            "status", "status",
            "createdAt", "createdAt",
            "updatedAt", "updatedAt"
    );

    private final SupplierService supplierService;
    private final AppProperties appProperties;

    public SupplierController(SupplierService supplierService, AppProperties appProperties) {
        this.supplierService = supplierService;
        this.appProperties = appProperties;
    }

    @GetMapping
    @PreAuthorize("@authz.hasCompanyPermission('SUPPLIER_VIEW')")
    @Operation(summary = "List and filter suppliers in the active company")
    public ResponseEntity<ApiResponse<PagedResponse<SupplierView>>> listSuppliers(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            SupplierFilterCriteria criteria,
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
                Sort.by(Sort.Direction.ASC, "supplierName")
        );
        return ResponseEntity.ok(ApiResponse.ok(
                "Suppliers retrieved successfully",
                supplierService.listSuppliers(
                        principal,
                        criteria != null ? criteria : new SupplierFilterCriteria(),
                        pageable
                )
        ));
    }

    @PostMapping
    @PreAuthorize("@authz.hasCompanyPermission('SUPPLIER_MANAGE')")
    @Operation(summary = "Create a supplier in the active company")
    public ResponseEntity<ApiResponse<SupplierView>> createSupplier(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @Valid @RequestBody CreateSupplierCommand command,
            HttpServletRequest request
    ) {
        SupplierView created = supplierService.createSupplier(
                principal, command, HttpRequestMetadata.clientIp(request)
        );
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Supplier created successfully", created));
    }

    @GetMapping("/{supplierId}")
    @PreAuthorize("@authz.hasCompanyPermission('SUPPLIER_VIEW')")
    @Operation(summary = "Retrieve supplier details including contacts and supplied variants")
    public ResponseEntity<ApiResponse<SupplierDetailView>> getSupplier(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID supplierId
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Supplier retrieved successfully",
                supplierService.getSupplier(principal, supplierId)
        ));
    }

    @PatchMapping("/{supplierId}")
    @PreAuthorize("@authz.hasCompanyPermission('SUPPLIER_MANAGE')")
    @Operation(summary = "Update a supplier profile or status")
    public ResponseEntity<ApiResponse<SupplierView>> updateSupplier(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID supplierId,
            @Valid @RequestBody UpdateSupplierCommand command,
            HttpServletRequest request
    ) {
        SupplierView updated = supplierService.updateSupplier(
                principal, supplierId, command, HttpRequestMetadata.clientIp(request)
        );
        return ResponseEntity.ok(ApiResponse.ok("Supplier updated successfully", updated));
    }

    @PostMapping("/{supplierId}/activate")
    @PreAuthorize("@authz.hasCompanyPermission('SUPPLIER_MANAGE')")
    @Operation(summary = "Activate a supplier")
    public ResponseEntity<ApiResponse<SupplierView>> activateSupplier(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID supplierId,
            HttpServletRequest request
    ) {
        SupplierView updated = supplierService.updateSupplierStatus(
                principal, supplierId, "ACTIVE", HttpRequestMetadata.clientIp(request)
        );
        return ResponseEntity.ok(ApiResponse.ok("Supplier activated successfully", updated));
    }

    @PostMapping("/{supplierId}/deactivate")
    @PreAuthorize("@authz.hasCompanyPermission('SUPPLIER_MANAGE')")
    @Operation(summary = "Deactivate a supplier")
    public ResponseEntity<ApiResponse<SupplierView>> deactivateSupplier(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID supplierId,
            HttpServletRequest request
    ) {
        SupplierView updated = supplierService.updateSupplierStatus(
                principal, supplierId, "INACTIVE", HttpRequestMetadata.clientIp(request)
        );
        return ResponseEntity.ok(ApiResponse.ok("Supplier deactivated successfully", updated));
    }

    @GetMapping("/{supplierId}/contacts")
    @PreAuthorize("@authz.hasCompanyPermission('SUPPLIER_VIEW')")
    @Operation(summary = "List contacts for a supplier")
    public ResponseEntity<ApiResponse<List<SupplierContactView>>> listSupplierContacts(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID supplierId
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Supplier contacts retrieved successfully",
                supplierService.listSupplierContacts(principal, supplierId)
        ));
    }

    @PostMapping("/{supplierId}/contacts")
    @PreAuthorize("@authz.hasCompanyPermission('SUPPLIER_MANAGE')")
    @Operation(summary = "Add a contact to a supplier")
    public ResponseEntity<ApiResponse<SupplierContactView>> addSupplierContact(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID supplierId,
            @Valid @RequestBody CreateSupplierContactCommand command,
            HttpServletRequest request
    ) {
        SupplierContactView created = supplierService.addSupplierContact(
                principal, supplierId, command, HttpRequestMetadata.clientIp(request)
        );
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Supplier contact added successfully", created));
    }

    @PatchMapping("/{supplierId}/contacts/{contactId}")
    @PreAuthorize("@authz.hasCompanyPermission('SUPPLIER_MANAGE')")
    @Operation(summary = "Update a supplier contact")
    public ResponseEntity<ApiResponse<SupplierContactView>> updateSupplierContact(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID supplierId,
            @PathVariable UUID contactId,
            @Valid @RequestBody UpdateSupplierContactCommand command,
            HttpServletRequest request
    ) {
        SupplierContactView updated = supplierService.updateSupplierContact(
                principal, supplierId, contactId, command, HttpRequestMetadata.clientIp(request)
        );
        return ResponseEntity.ok(ApiResponse.ok("Supplier contact updated successfully", updated));
    }

    @GetMapping("/{supplierId}/products")
    @PreAuthorize("@authz.hasCompanyPermission('SUPPLIER_VIEW')")
    @Operation(summary = "List product variants supplied by a supplier")
    public ResponseEntity<ApiResponse<List<SupplierProductView>>> listSupplierProducts(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID supplierId
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Supplier products retrieved successfully",
                supplierService.listSupplierProducts(principal, supplierId)
        ));
    }

    @PostMapping("/{supplierId}/products")
    @PreAuthorize("@authz.hasCompanyPermission('SUPPLIER_MANAGE')")
    @Operation(summary = "Map a catalog product variant to a supplier")
    public ResponseEntity<ApiResponse<SupplierProductView>> addSupplierProduct(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID supplierId,
            @Valid @RequestBody CreateSupplierProductCommand command,
            HttpServletRequest request
    ) {
        SupplierProductView created = supplierService.addSupplierProduct(
                principal, supplierId, command, HttpRequestMetadata.clientIp(request)
        );
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Supplier product mapping created successfully", created));
    }

    @PatchMapping("/{supplierId}/products/{mappingId}")
    @PreAuthorize("@authz.hasCompanyPermission('SUPPLIER_MANAGE')")
    @Operation(summary = "Update a supplier-to-product mapping")
    public ResponseEntity<ApiResponse<SupplierProductView>> updateSupplierProduct(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID supplierId,
            @PathVariable UUID mappingId,
            @Valid @RequestBody UpdateSupplierProductCommand command,
            HttpServletRequest request
    ) {
        SupplierProductView updated = supplierService.updateSupplierProduct(
                principal, supplierId, mappingId, command, HttpRequestMetadata.clientIp(request)
        );
        return ResponseEntity.ok(ApiResponse.ok("Supplier product mapping updated successfully", updated));
    }

    @DeleteMapping("/{supplierId}/products/{mappingId}")
    @PreAuthorize("@authz.hasCompanyPermission('SUPPLIER_MANAGE')")
    @Operation(summary = "Remove a supplier-to-product mapping")
    public ResponseEntity<ApiResponse<Void>> removeSupplierProduct(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID supplierId,
            @PathVariable UUID mappingId,
            HttpServletRequest request
    ) {
        supplierService.removeSupplierProduct(
                principal, supplierId, mappingId, HttpRequestMetadata.clientIp(request)
        );
        return ResponseEntity.ok(ApiResponse.ok("Supplier product mapping removed successfully", null));
    }
}

