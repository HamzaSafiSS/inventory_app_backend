package com.company.inventory.identity.application;

import com.company.inventory.common.api.PagedResponse;
import com.company.inventory.common.application.security.AuthenticatedPrincipal;
import com.company.inventory.tenant.application.CompanyView;
import jakarta.validation.constraints.NotBlank;
import org.springframework.data.domain.Pageable;

import java.time.Instant;
import java.util.UUID;

public interface PlatformAdminService {

    PagedResponse<PlatformUserView> listPlatformUsers(String search, String status, Pageable pageable);

    PlatformUserView updateUserStatus(
            AuthenticatedPrincipal principal,
            UUID targetUserId,
            UpdateUserStatusCommand command,
            String ipAddress
    );

    SupportAccessGrantView requestCompanySupportAccess(
            AuthenticatedPrincipal principal,
            UUID companyId,
            RequestSupportAccessCommand command,
            String ipAddress
    );

    void revokeCompanySupportAccess(
            AuthenticatedPrincipal principal,
            UUID grantId,
            String ipAddress
    );

    PlatformCompanyOverviewView getJustifiedCompanyOverview(
            AuthenticatedPrincipal principal,
            UUID companyId,
            String ipAddress
    );

    record UpdateUserStatusCommand(
            @NotBlank(message = "accountStatus is required") String accountStatus,
            String reason
    ) {
    }

    record RequestSupportAccessCommand(
            @NotBlank(message = "Current password re-verification is required") String currentPassword,
            @NotBlank(message = "Justification reason is required") String justification
    ) {
    }

    record PlatformUserView(
            UUID id,
            String fullName,
            String email,
            String phoneNumber,
            String accountStatus,
            boolean emailVerified,
            boolean superAdmin,
            Instant lastLoginAt,
            Instant createdAt
    ) {
    }

    record SupportAccessGrantView(
            UUID grantId,
            UUID superAdminUserId,
            UUID companyId,
            String justification,
            String status,
            Instant grantedAt,
            Instant expiresAt
    ) {
    }

    record PlatformCompanyOverviewView(
            CompanyView company,
            long branchCount,
            long warehouseCount,
            long membershipCount,
            UUID supportGrantId
    ) {
    }
}

