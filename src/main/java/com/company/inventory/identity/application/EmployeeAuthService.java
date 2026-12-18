package com.company.inventory.identity.application;

import com.company.inventory.common.application.security.AuthenticatedPrincipal;
import com.company.inventory.tenant.application.ActiveCompanyContextView;
import com.company.inventory.tenant.application.MembershipSummaryView;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.Set;
import java.util.UUID;

public interface EmployeeAuthService {

    UserProfileView registerInternalUser(RegisterInternalUserCommand command, String ipAddress);

    UserProfileView registerCompanyOwner(RegisterCompanyOwnerCommand command, String ipAddress);

    AuthResult login(LoginCommand command, UUID requestedCompanyIdHeader, String ipAddress, String userAgent);

    AuthResult refresh(String rawRefreshToken, UUID requestedCompanyIdHeader, String ipAddress, String userAgent);

    void logout(String rawRefreshToken, AuthenticatedPrincipal principal, String ipAddress);

    void logoutAll(AuthenticatedPrincipal principal, String ipAddress);

    void forgotPassword(ForgotPasswordCommand command, String ipAddress);

    void resetPassword(ResetPasswordCommand command, String ipAddress);

    void changePassword(AuthenticatedPrincipal principal, ChangePasswordCommand command, String ipAddress);

    UserProfileView activateAccount(ActivateAccountCommand command, String ipAddress);

    CurrentUserView getCurrentUser(AuthenticatedPrincipal principal);

    List<MembershipSummaryView> listMyMemberships(AuthenticatedPrincipal principal);

    AuthResult switchActiveCompany(
            AuthenticatedPrincipal principal,
            SwitchCompanyCommand command,
            String ipAddress
    );

    ActiveCompanyContextView getCurrentCompanyContext(AuthenticatedPrincipal principal);

    Set<String> getMyPermissions(AuthenticatedPrincipal principal);

    List<TokenSessionPort.SessionView> listMySessions(AuthenticatedPrincipal principal);

    void revokeMySession(AuthenticatedPrincipal principal, UUID sessionId, String ipAddress);

    record RegisterInternalUserCommand(
            @NotBlank(message = "Full name is required") @Size(max = 150) String fullName,
            @NotBlank(message = "Email is required") @Email(message = "Invalid email format") @Size(max = 255) String email,
            @Size(max = 32) String phoneNumber,
            @NotBlank(message = "Password is required") String password
    ) {
    }

    record RegisterCompanyOwnerCommand(
            @NotBlank(message = "Full name is required") @Size(max = 150) String fullName,
            @NotBlank(message = "Email is required") @Email(message = "Invalid email format") @Size(max = 255) String email,
            @Size(max = 32) String phoneNumber,
            @NotBlank(message = "Password is required") String password
    ) {
    }

    record LoginCommand(
            @NotBlank(message = "Email is required") @Email(message = "Invalid email format") String email,
            @NotBlank(message = "Password is required") String password,
            UUID companyId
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

    record ChangePasswordCommand(
            @NotBlank(message = "Current password is required") String currentPassword,
            @NotBlank(message = "New password is required") String newPassword
    ) {
    }

    record ActivateAccountCommand(
            @NotBlank(message = "Activation token is required") String token,
            String password,
            @Size(max = 150) String fullName
    ) {
    }

    record SwitchCompanyCommand(
            @NotNull(message = "companyId is required") UUID companyId
    ) {
    }

    record AuthTokenResponse(
            String tokenType,
            String accessToken,
            long expiresInSeconds,
            UserProfileView user,
            ActiveCompanyContextView activeCompany,
            List<MembershipSummaryView> memberships,
            boolean requiresCompanySelection
    ) {
    }

    record AuthResult(
            AuthTokenResponse responseBody,
            String rawRefreshToken,
            long refreshTokenExpiresInSeconds
    ) {
    }

    record UserProfileView(
            UUID id,
            String fullName,
            String email,
            String phoneNumber,
            String actorType,
            String accountStatus,
            boolean emailVerified,
            boolean companyOwner
    ) {
    }

    record CurrentUserView(
            UserProfileView user,
            ActiveCompanyContextView activeCompany,
            List<MembershipSummaryView> memberships
    ) {
    }
}

