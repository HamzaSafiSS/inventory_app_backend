package com.company.inventory.identity.application;

import com.company.inventory.common.api.PagedResponse;
import com.company.inventory.common.application.security.AuthenticatedPrincipal;
import com.company.inventory.organization.application.LocationAssignmentSpec;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import org.springframework.data.domain.Pageable;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

public interface UserManagementService {

    PagedResponse<CompanyUserView> listCompanyUsers(AuthenticatedPrincipal principal, Pageable pageable);

    CompanyUserView createCompanyUser(
            AuthenticatedPrincipal principal,
            CreateCompanyUserCommand command,
            String ipAddress
    );

    CompanyUserView createCompanyAdministrator(
            AuthenticatedPrincipal principal,
            UUID companyId,
            CreateCompanyAdministratorCommand command,
            String ipAddress
    );

    List<CompanyUserView> listCompanyAdministrators(AuthenticatedPrincipal principal, UUID companyId);

    CompanyUserView getCompanyUser(AuthenticatedPrincipal principal, UUID userId);

    CompanyUserView updateCompanyUser(
            AuthenticatedPrincipal principal,
            UUID userId,
            UpdateCompanyUserCommand command,
            String ipAddress
    );

    record CreateCompanyUserCommand(
            @NotBlank(message = "Full name is required") @Size(max = 150) String fullName,
            @NotBlank(message = "Email is required") @Email(message = "Invalid email format") @Size(max = 255) String email,
            @Size(max = 32) String phoneNumber,
            String initialPassword,
            boolean sendActivationToken,
            @NotEmpty(message = "At least one roleId is required") Set<UUID> roleIds,
            @Valid List<LocationAssignmentSpec> locationAssignments
    ) {
    }

    record CreateCompanyAdministratorCommand(
            @NotBlank(message = "Full name is required") @Size(max = 150) String fullName,
            @NotBlank(message = "Email is required") @Email(message = "Invalid email format") @Size(max = 255) String email,
            @Size(max = 32) String phoneNumber,
            String initialPassword,
            boolean sendActivationToken
    ) {
    }

    record UpdateCompanyUserCommand(
            @Size(max = 150) String fullName,
            @Size(max = 32) String phoneNumber,
            String membershipStatus
    ) {
    }

    record CompanyUserView(
            UUID userId,
            UUID membershipId,
            UUID companyId,
            String fullName,
            String email,
            String phoneNumber,
            String accountStatus,
            String membershipStatus,
            Set<String> roles,
            Instant lastLoginAt
    ) {
    }
}

