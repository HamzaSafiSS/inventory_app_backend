package com.company.inventory.tenant.application;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CreateCompanyCommand(
        @NotBlank(message = "Company code is required")
        @Size(max = 50, message = "Company code must not exceed 50 characters")
        String companyCode,

        @NotBlank(message = "Company name is required")
        @Size(max = 200, message = "Company name must not exceed 200 characters")
        String companyName,

        @Size(max = 200) String legalName,
        @Size(max = 100) String businessRegistrationNumber,
        @Size(max = 100) String taxIdentificationNumber,
        @Email(message = "Invalid company email format") @Size(max = 255) String email,
        @Size(max = 32) String phoneNumber,
        String address,
        @Size(max = 3) String defaultCurrency,
        @Size(max = 10) String defaultLanguage
) {
}

