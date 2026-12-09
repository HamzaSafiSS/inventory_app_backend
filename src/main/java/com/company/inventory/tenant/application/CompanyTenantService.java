package com.company.inventory.tenant.application;

import com.company.inventory.common.application.security.AuthenticatedPrincipal;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Public application interface for tenant-scoped company profile, settings, and inventory policy operations.
 */
public interface CompanyTenantService {

    CompanyView getCurrentCompany(AuthenticatedPrincipal principal);

    CompanyView updateCurrentCompanyProfile(
            AuthenticatedPrincipal principal,
            UpdateCurrentCompanyProfileCommand command,
            String ipAddress
    );

    List<CompanySettingView> listSettings(AuthenticatedPrincipal principal, String categoryFilter);

    CompanySettingView upsertSetting(
            AuthenticatedPrincipal principal,
            UpsertCompanySettingCommand command,
            String ipAddress
    );

    void deleteSetting(
            AuthenticatedPrincipal principal,
            String category,
            String key,
            String ipAddress
    );

    CompanyInventoryPolicyView getInventoryPolicy(AuthenticatedPrincipal principal);

    CompanyInventoryPolicyView updateInventoryPolicy(
            AuthenticatedPrincipal principal,
            UpdateInventoryPolicyCommand command,
            String ipAddress
    );

    record UpdateCurrentCompanyProfileCommand(
            @Size(max = 200) String companyName,
            @Size(max = 200) String legalName,
            @Size(max = 100) String businessRegistrationNumber,
            @Size(max = 100) String taxIdentificationNumber,
            @Email(message = "Invalid company email format") @Size(max = 255) String email,
            @Size(max = 32) String phoneNumber,
            String address,
            @Pattern(regexp = "^$|^[A-Za-z]{3}$", message = "Currency code must be a 3-letter ISO code") String defaultCurrency,
            @Size(max = 10) String defaultLanguage
    ) {
    }

    record UpsertCompanySettingCommand(
            @NotBlank(message = "settingCategory is required")
            @Size(max = 80)
            String settingCategory,
            @NotBlank(message = "settingKey is required")
            @Size(max = 120)
            String settingKey,
            @NotBlank(message = "settingValue is required")
            @Size(max = 4000)
            String settingValue,
            @Size(max = 1000)
            String description
    ) {
    }

    record CompanySettingView(
            UUID id,
            UUID companyId,
            String settingCategory,
            String settingKey,
            String settingValue,
            String description,
            UUID updatedByUserId,
            Instant updatedAt
    ) {
    }

    record UpdateInventoryPolicyCommand(
            @NotNull(message = "onlineReservationDurationMinutes is required")
            @Min(value = 1, message = "onlineReservationDurationMinutes must be at least 1 minute")
            @Max(value = 43200, message = "onlineReservationDurationMinutes must not exceed 43200 minutes")
            Integer onlineReservationDurationMinutes,
            @Size(max = 2000)
            String reservationExpiryConditions,
            @NotBlank(message = "defaultReservationPolicy is required")
            String defaultReservationPolicy,
            @NotNull(message = "staffOrderAutoExpire is required")
            Boolean staffOrderAutoExpire
    ) {
    }

    record CompanyInventoryPolicyView(
            UUID id,
            UUID companyId,
            Integer onlineReservationDurationMinutes,
            String reservationExpiryConditions,
            String defaultReservationPolicy,
            boolean staffOrderAutoExpire,
            Instant updatedAt
    ) {
    }
}

