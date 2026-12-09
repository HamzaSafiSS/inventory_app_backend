package com.company.inventory.customer.application;

import com.company.inventory.common.api.PagedResponse;
import com.company.inventory.common.application.security.AuthenticatedPrincipal;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.data.domain.Pageable;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface CustomerAdminService {

    default PagedResponse<CustomerView> listCompanyCustomers(AuthenticatedPrincipal principal, Pageable pageable) {
        return listCompanyCustomers(principal, new CustomerFilterCriteria(), pageable);
    }

    PagedResponse<CustomerView> listCompanyCustomers(
            AuthenticatedPrincipal principal,
            CustomerFilterCriteria criteria,
            Pageable pageable
    );

    CustomerView createCompanyCustomer(
            AuthenticatedPrincipal principal,
            CreateCustomerCommand command,
            String ipAddress
    );

    CustomerView getCompanyCustomer(AuthenticatedPrincipal principal, UUID customerId);

    CustomerDetailView getCompanyCustomerDetail(AuthenticatedPrincipal principal, UUID customerId);

    CustomerView updateCompanyCustomer(
            AuthenticatedPrincipal principal,
            UUID customerId,
            UpdateCustomerCommand command,
            String ipAddress
    );

    CustomerView updateCustomerStatus(
            AuthenticatedPrincipal principal,
            UUID customerId,
            String targetStatus,
            String ipAddress
    );

    List<CustomerAddressView> listCustomerAddresses(AuthenticatedPrincipal principal, UUID customerId);

    CustomerAddressView addCustomerAddress(
            AuthenticatedPrincipal principal,
            UUID customerId,
            CreateCustomerAddressCommand command,
            String ipAddress
    );

    CustomerAddressView updateCustomerAddress(
            AuthenticatedPrincipal principal,
            UUID customerId,
            UUID addressId,
            UpdateCustomerAddressCommand command,
            String ipAddress
    );

    List<CustomerContactView> listCustomerContacts(AuthenticatedPrincipal principal, UUID customerId);

    CustomerContactView addCustomerContact(
            AuthenticatedPrincipal principal,
            UUID customerId,
            CreateCustomerContactCommand command,
            String ipAddress
    );

    CustomerContactView updateCustomerContact(
            AuthenticatedPrincipal principal,
            UUID customerId,
            UUID contactId,
            UpdateCustomerContactCommand command,
            String ipAddress
    );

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

    record UpdateCustomerCommand(
            String customerType,
            @Size(max = 200) String customerName,
            @Email(message = "Invalid email format") @Size(max = 255) String email,
            @Size(max = 32) String phoneNumber,
            @Size(max = 100) String taxIdentificationNumber,
            String status
    ) {
    }

    record CreateCustomerAddressCommand(
            String addressType,
            @Size(max = 100) String country,
            @Size(max = 100) String region,
            @NotBlank(message = "city is required") @Size(max = 100) String city,
            @Size(max = 100) String subCity,
            @Size(max = 200) String street,
            @Size(max = 2000) String addressDescription,
            Boolean isDefault
    ) {
    }

    record UpdateCustomerAddressCommand(
            String addressType,
            @Size(max = 100) String country,
            @Size(max = 100) String region,
            @Size(max = 100) String city,
            @Size(max = 100) String subCity,
            @Size(max = 200) String street,
            @Size(max = 2000) String addressDescription,
            Boolean isDefault,
            String status
    ) {
    }

    record CreateCustomerContactCommand(
            @NotBlank(message = "contactName is required") @Size(max = 150) String contactName,
            @Email(message = "Invalid contact email format") @Size(max = 255) String email,
            @Size(max = 32) String phoneNumber,
            @Size(max = 100) String position,
            Boolean isPrimaryContact
    ) {
    }

    record UpdateCustomerContactCommand(
            @Size(max = 150) String contactName,
            @Email(message = "Invalid contact email format") @Size(max = 255) String email,
            @Size(max = 32) String phoneNumber,
            @Size(max = 100) String position,
            Boolean isPrimaryContact,
            String status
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

    record CustomerDetailView(
            UUID id,
            UUID companyId,
            String customerType,
            String customerName,
            String email,
            String phoneNumber,
            String taxIdentificationNumber,
            String status,
            List<CustomerAddressView> addresses,
            List<CustomerContactView> contacts,
            Instant createdAt,
            Instant updatedAt
    ) {
    }

    record CustomerAddressView(
            UUID id,
            UUID companyId,
            UUID customerId,
            String addressType,
            String country,
            String region,
            String city,
            String subCity,
            String street,
            String addressDescription,
            boolean isDefault,
            String status,
            Instant createdAt,
            Instant updatedAt
    ) {
    }

    record CustomerContactView(
            UUID id,
            UUID companyId,
            UUID customerId,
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
