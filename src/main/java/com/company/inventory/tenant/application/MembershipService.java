package com.company.inventory.tenant.application;

import com.company.inventory.common.api.PagedResponse;
import org.springframework.data.domain.Pageable;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

public interface MembershipService {

    List<MembershipSummaryView> listUserMemberships(UUID userId);

    List<MembershipSummaryView> listActiveUserMemberships(UUID userId);

    ResolvedMembershipAuthorization requireActiveMembership(UUID userId, UUID companyId);

    Optional<ResolvedMembershipAuthorization> findActiveMembership(UUID userId, UUID companyId);

    boolean hasActiveMembershipInCompany(UUID userId, UUID companyId);

    boolean membershipExistsInCompany(UUID companyId, UUID membershipId);

    Optional<CompanyMembershipView> findMembershipInCompany(UUID companyId, UUID membershipId);

    Optional<CompanyMembershipView> findUserMembershipInCompany(UUID userId, UUID companyId);

    PagedResponse<CompanyMembershipView> listCompanyMemberships(UUID companyId, Pageable pageable);

    PagedResponse<CompanyMembershipView> listVisibleCompanyMemberships(
            UUID companyId,
            Set<String> actorRoles,
            Pageable pageable
    );

    CompanyMembershipView provisionMembership(
            UUID companyId,
            UUID targetUserId,
            Set<UUID> roleIds,
            UUID actorUserId,
            boolean actorIsSuperAdmin,
            Set<String> actorRoles,
            Set<String> actorPermissions,
            String ipAddress
    );

    CompanyMembershipView provisionOwnerMembership(UUID companyId, UUID ownerUserId, String ipAddress);

    CompanyMembershipView activateMembership(
            UUID companyId,
            UUID membershipId,
            UUID actorUserId,
            Set<String> actorRoles,
            String ipAddress
    );

    CompanyMembershipView deactivateMembership(
            UUID companyId,
            UUID membershipId,
            UUID actorUserId,
            Set<String> actorRoles,
            String ipAddress
    );

    CompanyMembershipView replaceMembershipRoles(
            UUID companyId,
            UUID membershipId,
            Set<UUID> roleIds,
            UUID actorUserId,
            Set<String> actorRoles,
            Set<String> actorPermissions,
            String ipAddress
    );

    void validateAssignableRoleIds(
            UUID companyId,
            Set<UUID> roleIds,
            boolean actorIsSuperAdmin,
            Set<String> actorRoles,
            Set<String> actorPermissions
    );

    Set<UUID> resolveCompanyRoleIdsByCodes(UUID companyId, Set<String> roleCodes);

    Set<String> resolvePlatformPermissions(Set<String> platformRoleCodes);
}

