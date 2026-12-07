package com.company.inventory.tenant.application;

import java.time.Instant;
import java.util.UUID;

public record CompanyView(
        UUID id,
        String companyCode,
        String companyName,
        String legalName,
        String businessRegistrationNumber,
        String taxIdentificationNumber,
        String email,
        String phoneNumber,
        String address,
        String defaultCurrency,
        String defaultLanguage,
        String status,
        Instant createdAt
) {
}

