package com.company.inventory.customer.application;

import com.company.inventory.common.api.PagedResponse;
import com.company.inventory.common.application.security.AuthenticatedPrincipal;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.data.domain.Pageable;

import java.time.Instant;
import java.util.UUID;

public interface CustomerAdminService {

    PagedResponse<CustomerView> listCompanyCustomers(AuthenticatedPrincipal principal, Pageable pageable);

    CustomerView createCompanyCustomer(
            AuthenticatedPrincipal principal,
            CreateCustomerCommand command,
            String ipAddress
    );

    CustomerView getCompanyCustomer(AuthenticatedPrincipal principal, UUID customerId);

    CustomerPortalLinkView linkPortalAccountToCustomer(
            AuthenticatedPrincipal principal,
            UUID customerId,
            LinkPortalAccountCommand command,
            String ipAddress
    );

    record CreateCustomerCommand(
            String customerType,
            @NotBlank(message = "Customer name is required") @Size(max = 200) String customerName,
            @Email(message = "Invalid email format") @Size(max = 255) String email,
            @Size(max = 32) String phoneNumber,
            @Size(max = 100) String taxIdentificationNumber
    ) {
    }

    record LinkPortalAccountCommand(
            UUID customerAccountId,
            @Email(message = "Invalid portal account email") String customerAccountEmail
    ) {
    }

    record CustomerView(
            UUID id,
            UUID companyId,
            String customerType,
            String customerName,
            String email,
            String phoneNumber,
            String taxIdentificationNumber,
            String status,
            Instant createdAt
    ) {
    }

    record CustomerPortalLinkView(
            UUID linkId,
            UUID companyId,
            UUID customerId,
            UUID customerAccountId,
            String linkStatus,
            Instant linkedAt
    ) {
    }
}

