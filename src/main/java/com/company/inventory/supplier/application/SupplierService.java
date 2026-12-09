package com.company.inventory.supplier.application;

import com.company.inventory.common.api.PagedResponse;
import com.company.inventory.common.application.security.AuthenticatedPrincipal;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.data.domain.Pageable;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Public application interface for the {@code supplier} module.
 */
public interface SupplierService {

    PagedResponse<SupplierView> listSuppliers(
            AuthenticatedPrincipal principal,
            SupplierFilterCriteria criteria,
            Pageable pageable
    );

    SupplierView createSupplier(AuthenticatedPrincipal principal, CreateSupplierCommand command, String ipAddress);

    SupplierDetailView getSupplier(AuthenticatedPrincipal principal, UUID supplierId);

    SupplierView updateSupplier(
            AuthenticatedPrincipal principal,
            UUID supplierId,
            UpdateSupplierCommand command,
            String ipAddress
    );

    SupplierView updateSupplierStatus(
            AuthenticatedPrincipal principal,
            UUID supplierId,
            String targetStatus,
            String ipAddress
    );

    List<SupplierContactView> listSupplierContacts(AuthenticatedPrincipal principal, UUID supplierId);

    SupplierContactView addSupplierContact(
            AuthenticatedPrincipal principal,
            UUID supplierId,
            CreateSupplierContactCommand command,
            String ipAddress
    );

    SupplierContactView updateSupplierContact(
            AuthenticatedPrincipal principal,
            UUID supplierId,
            UUID contactId,
            UpdateSupplierContactCommand command,
            String ipAddress
    );

    List<SupplierProductView> listSupplierProducts(AuthenticatedPrincipal principal, UUID supplierId);

    SupplierProductView addSupplierProduct(
            AuthenticatedPrincipal principal,
            UUID supplierId,
            CreateSupplierProductCommand command,
            String ipAddress
    );

    SupplierProductView updateSupplierProduct(
            AuthenticatedPrincipal principal,
            UUID supplierId,
            UUID mappingId,
            UpdateSupplierProductCommand command,
            String ipAddress
    );

    void removeSupplierProduct(
            AuthenticatedPrincipal principal,
            UUID supplierId,
            UUID mappingId,
            String ipAddress
    );

    // Commands
    record CreateSupplierCommand(
            @Size(max = 50) String supplierCode,
            @NotBlank(message = "supplierName is required") @Size(max = 200) String supplierName,
            @Size(max = 100) String businessRegistrationNumber,
            @Size(max = 100) String taxIdentificationNumber,
            @Email(message = "Invalid supplier email format") @Size(max = 255) String email,
            @Size(max = 32) String phoneNumber,
            @Size(max = 2000) String address
    ) {
    }

    record UpdateSupplierCommand(
            @Size(max = 50) String supplierCode,
            Boolean clearSupplierCode,
            @Size(max = 200) String supplierName,
            @Size(max = 100) String businessRegistrationNumber,
            @Size(max = 100) String taxIdentificationNumber,
            @Email(message = "Invalid supplier email format") @Size(max = 255) String email,
            @Size(max = 32) String phoneNumber,
            @Size(max = 2000) String address,
            String status
    ) {
    }

    record CreateSupplierContactCommand(
            @NotBlank(message = "contactName is required") @Size(max = 150) String contactName,
            @Email(message = "Invalid contact email format") @Size(max = 255) String email,
            @Size(max = 32) String phoneNumber,
            @Size(max = 100) String position,
            Boolean isPrimaryContact
    ) {
    }

    record UpdateSupplierContactCommand(
            @Size(max = 150) String contactName,
            @Email(message = "Invalid contact email format") @Size(max = 255) String email,
            @Size(max = 32) String phoneNumber,
            @Size(max = 100) String position,
            Boolean isPrimaryContact,
            String status
    ) {
    }

    record CreateSupplierProductCommand(
            @NotNull(message = "productVariantId is required") UUID productVariantId,
            @Size(max = 100) String supplierSku,
            @DecimalMin(value = "0.0", inclusive = true, message = "lastPurchasePrice must not be negative")
            BigDecimal lastPurchasePrice,
            @Pattern(regexp = "^$|^[A-Za-z]{3}$", message = "Currency code must be a 3-letter ISO code")
            String currency,
            Boolean isPreferredSupplier
    ) {
    }

    record UpdateSupplierProductCommand(
            @Size(max = 100) String supplierSku,
            Boolean clearSupplierSku,
            @DecimalMin(value = "0.0", inclusive = true, message = "lastPurchasePrice must not be negative")
            BigDecimal lastPurchasePrice,
            Boolean clearLastPurchasePrice,
            @Pattern(regexp = "^$|^[A-Za-z]{3}$", message = "Currency code must be a 3-letter ISO code")
            String currency,
            Boolean isPreferredSupplier,
            String status
    ) {
    }

    // Views
    record SupplierView(
            UUID id,
            UUID companyId,
            String supplierCode,
            String supplierName,
            String businessRegistrationNumber,
            String taxIdentificationNumber,
            String email,
            String phoneNumber,
            String address,
            String status,
            Instant createdAt,
            Instant updatedAt
    ) {
    }

    record SupplierDetailView(
            UUID id,
            UUID companyId,
            String supplierCode,
            String supplierName,
            String businessRegistrationNumber,
            String taxIdentificationNumber,
            String email,
            String phoneNumber,
            String address,
            String status,
            List<SupplierContactView> contacts,
            List<SupplierProductView> products,
            Instant createdAt,
            Instant updatedAt
    ) {
    }

    record SupplierContactView(
            UUID id,
            UUID companyId,
            UUID supplierId,
            String contactName,
            String email,
            String phoneNumber,
            String position,
            boolean isPrimaryContact,
            String status,
            Instant createdAt,
            Instant updatedAt
    ) {
    }

    record SupplierProductView(
            UUID id,
            UUID companyId,
            UUID supplierId,
            UUID productVariantId,
            String sku,
            String variantName,
            String productName,
            String supplierSku,
            BigDecimal lastPurchasePrice,
            String currency,
            boolean isPreferredSupplier,
            String status,
            Instant createdAt,
            Instant updatedAt
    ) {
    }
}

