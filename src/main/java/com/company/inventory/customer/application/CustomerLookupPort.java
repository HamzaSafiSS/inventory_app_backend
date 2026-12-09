package com.company.inventory.customer.application;

import java.util.Optional;
import java.util.UUID;

/**
 * Public cross-module lookup contract for company-scoped customers and delivery addresses.
 * Allows order, delivery, payment, and returns modules to verify customer ownership without
 * bypassing {@code customer} module boundaries.
 */
public interface CustomerLookupPort {

    Optional<CustomerSummary> findCustomer(UUID companyId, UUID customerId);

    CustomerSummary requireCustomer(UUID companyId, UUID customerId);

    CustomerSummary requireActiveCustomer(UUID companyId, UUID customerId);

    Optional<CustomerAddressSummary> findAddress(UUID companyId, UUID customerId, UUID addressId);

    record CustomerSummary(
            UUID customerId,
            UUID companyId,
            String customerType,
            String customerName,
            String email,
            String phoneNumber,
            String status
    ) {
    }

    record CustomerAddressSummary(
            UUID addressId,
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
            String status
    ) {
    }
}

