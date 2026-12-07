package com.company.inventory.identity.application;

import java.util.Optional;
import java.util.UUID;

/**
 * SPI implemented by the {@code customer} module so {@code identity} can validate
 * active {@code CustomerAccount} principals during JWT authentication without
 * importing {@code customer.domain} or {@code customer.infrastructure}.
 */
public interface CustomerPrincipalLookup {

    Optional<CustomerPrincipalStatus> findActiveCustomerAccount(UUID customerAccountId);

    record CustomerPrincipalStatus(
            UUID customerAccountId,
            String email,
            String fullName,
            boolean active
    ) {
    }
}

