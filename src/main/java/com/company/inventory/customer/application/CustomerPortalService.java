package com.company.inventory.customer.application;

import com.company.inventory.common.application.security.AuthenticatedPrincipal;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface CustomerPortalService {

    CustomerAccountView register(RegisterCustomerAccountCommand command, String ipAddress);

    CustomerAuthResult login(LoginCustomerAccountCommand command, String ipAddress, String userAgent);

    CustomerAuthResult refresh(String rawRefreshToken, String ipAddress, String userAgent);

    void logout(String rawRefreshToken, AuthenticatedPrincipal principal, String ipAddress);

    void forgotPassword(ForgotPasswordCommand command, String ipAddress);

    void resetPassword(ResetPasswordCommand command, String ipAddress);

    CustomerPortalProfileView getPortalProfile(AuthenticatedPrincipal principal);

    List<LinkedCompanyView> listLinkedCompanies(AuthenticatedPrincipal principal);

    LinkedCustomerView getLinkedCustomer(AuthenticatedPrincipal principal, UUID customerId, String ipAddress);

    List<LinkedCustomerAddressView> listLinkedCustomerAddresses(
            AuthenticatedPrincipal principal,
            UUID customerId,
            String ipAddress
    );

    record RegisterCustomerAccountCommand(
            @NotBlank(message = "Full name is required") @Size(max = 150) String fullName,
            @NotBlank(message = "Email is required") @Email(message = "Invalid email format") @Size(max = 255) String email,
            @Size(max = 32) String phoneNumber,
            @NotBlank(message = "Password is required") String password
    ) {
    }

    record LoginCustomerAccountCommand(
            @NotBlank(message = "Email is required") @Email(message = "Invalid email format") String email,
            @NotBlank(message = "Password is required") String password
    ) {
    }

    record ForgotPasswordCommand(
            @NotBlank(message = "Email is required") @Email(message = "Invalid email format") String email
    ) {
    }

    record ResetPasswordCommand(
            @NotBlank(message = "Reset token is required") String token,
            @NotBlank(message = "New password is required") String newPassword
    ) {
    }

    record CustomerAccountView(
            UUID id,
            String fullName,
            String email,
            String phoneNumber,
            String accountStatus,
            boolean emailVerified
    ) {
    }

    record LinkedCompanyView(
            UUID companyId,
            String companyCode,
            String companyName,
            UUID customerId,
            String customerName,
            String linkStatus,
            Instant linkedAt
    ) {
    }

    record LinkedCustomerView(
            UUID customerId,
            UUID companyId,
            String customerType,
            String customerName,
            String email,
            String phoneNumber,
            String status
    ) {
    }

    record LinkedCustomerAddressView(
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
            String status
    ) {
    }

    record CustomerPortalProfileView(
            CustomerAccountView account,
            List<LinkedCompanyView> linkedCompanies
    ) {
    }

    record CustomerAuthTokenResponse(
            String tokenType,
            String accessToken,
            long expiresInSeconds,
            CustomerAccountView account
    ) {
    }

    record CustomerAuthResult(
            CustomerAuthTokenResponse responseBody,
            String rawRefreshToken,
            long refreshTokenExpiresInSeconds
    ) {
    }
}

