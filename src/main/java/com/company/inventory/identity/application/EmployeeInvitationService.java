package com.company.inventory.identity.application;

import com.company.inventory.common.application.security.AuthenticatedPrincipal;
import com.company.inventory.organization.application.LocationAssignmentSpec;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

public interface EmployeeInvitationService {

    InvitationView inviteEmployee(
            AuthenticatedPrincipal principal,
            InviteEmployeeCommand command,
            String ipAddress
    );

    List<InvitationView> listCompanyInvitations(AuthenticatedPrincipal principal);

    void revokeInvitation(AuthenticatedPrincipal principal, UUID invitationId, String ipAddress);

    AcceptInvitationResult acceptInvitation(AcceptInvitationCommand command, String ipAddress);

    record InviteEmployeeCommand(
            @NotBlank(message = "Invited email is required")
            @Email(message = "Invalid email format")
            @Size(max = 255)
            String email,

            @Size(max = 150)
            String fullName,

            @NotEmpty(message = "At least one roleId is required")
            Set<UUID> roleIds,

            @Valid
            List<LocationAssignmentSpec> locationAssignments
    ) {
    }

    record AcceptInvitationCommand(
            @NotBlank(message = "Invitation token is required")
            String token,

            @Size(max = 150)
            String fullName,

            String password,

            String currentPassword
    ) {
    }

    record InvitationView(
            UUID id,
            UUID companyId,
            String invitedEmail,
            String invitedFullName,
            String status,
            Set<UUID> roleIds,
            List<LocationAssignmentSpec> locationAssignments,
            Instant expiresAt,
            Instant acceptedAt,
            Instant createdAt
    ) {
    }

    record AcceptInvitationResult(
            UUID userId,
            UUID companyId,
            UUID membershipId,
            String email,
            Set<String> roles
    ) {
    }
}

