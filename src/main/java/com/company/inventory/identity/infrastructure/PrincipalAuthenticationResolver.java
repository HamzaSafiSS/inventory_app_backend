package com.company.inventory.identity.infrastructure;

import com.company.inventory.audit.application.AuditEventPublisher;
import com.company.inventory.audit.application.AuditEventRequest;
import com.company.inventory.common.api.ApiPaths;
import com.company.inventory.common.application.security.AuthenticatedPrincipal;
import com.company.inventory.common.exception.ForbiddenException;
import com.company.inventory.common.exception.UnauthorizedException;
import com.company.inventory.identity.application.CustomerPrincipalLookup;
import com.company.inventory.identity.application.TokenSessionPort;
import com.company.inventory.identity.domain.AccountStatus;
import com.company.inventory.identity.domain.PlatformAssignmentStatus;
import com.company.inventory.identity.domain.PlatformRoleAssignmentEntity;
import com.company.inventory.identity.domain.PrincipalType;
import com.company.inventory.identity.domain.UserEntity;
import com.company.inventory.organization.application.LocationScopePort;
import com.company.inventory.organization.application.LocationScopeSnapshot;
import com.company.inventory.tenant.application.MembershipService;
import com.company.inventory.tenant.application.ResolvedMembershipAuthorization;
import com.company.inventory.tenant.application.SystemRoleCodes;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Service
class PrincipalAuthenticationResolver {

    private final JwtTokenService jwtTokenService;
    private final TokenSessionPort tokenSessionPort;
    private final UserRepository userRepository;
    private final PlatformRoleAssignmentRepository platformRoleAssignmentRepository;
    private final MembershipService membershipService;
    private final LocationScopePort locationScopePort;
    private final ObjectProvider<CustomerPrincipalLookup> customerPrincipalLookupProvider;
    private final AuditEventPublisher auditEventPublisher;

    PrincipalAuthenticationResolver(
            JwtTokenService jwtTokenService,
            TokenSessionPort tokenSessionPort,
            UserRepository userRepository,
            PlatformRoleAssignmentRepository platformRoleAssignmentRepository,
            MembershipService membershipService,
            LocationScopePort locationScopePort,
            ObjectProvider<CustomerPrincipalLookup> customerPrincipalLookupProvider,
            AuditEventPublisher auditEventPublisher
    ) {
        this.jwtTokenService = jwtTokenService;
        this.tokenSessionPort = tokenSessionPort;
        this.userRepository = userRepository;
        this.platformRoleAssignmentRepository = platformRoleAssignmentRepository;
        this.membershipService = membershipService;
        this.locationScopePort = locationScopePort;
        this.customerPrincipalLookupProvider = customerPrincipalLookupProvider;
        this.auditEventPublisher = auditEventPublisher;
    }

    @Transactional(readOnly = true)
    AuthenticatedPrincipal resolveFromBearerToken(
            String rawAccessToken,
            UUID headerCompanyId,
            String requestUri,
            String ipAddress
    ) {
        JwtTokenService.ParsedAccessToken claims = jwtTokenService.parseAndValidate(rawAccessToken);

        if (!tokenSessionPort.isSessionActive(claims.sessionId(), claims.principalId())) {
            throw new UnauthorizedException("SESSION_REVOKED", "Authentication session is no longer active");
        }

        if (PrincipalType.CUSTOMER_PORTAL.name().equals(claims.actorType())) {
            return resolveCustomerPortalPrincipal(claims, requestUri, ipAddress);
        }

        UserEntity user = userRepository.findById(claims.principalId())
                .orElseThrow(() -> new UnauthorizedException("INVALID_TOKEN", "User account no longer exists"));
        if (user.getAccountStatus() != AccountStatus.ACTIVE) {
            throw new ForbiddenException("ACCOUNT_DISABLED", "User account is not active");
        }

        boolean isPlatformRequest = requestUri != null && requestUri.startsWith(ApiPaths.PLATFORM_BASE);
        if (PrincipalType.SUPER_ADMIN.name().equals(claims.actorType())) {
            List<PlatformRoleAssignmentEntity> platformRoles = platformRoleAssignmentRepository
                    .findAllByUserIdAndStatus(user.getId(), PlatformAssignmentStatus.ACTIVE);
            if (platformRoles.isEmpty()) {
                throw new ForbiddenException("PLATFORM_PRIVILEGE_REVOKED", "Platform administrator privileges are not active");
            }

            if (isPlatformRequest || (headerCompanyId == null && claims.companyId() == null)) {
                Set<String> platformPerms = membershipService.resolvePlatformPermissions(
                        Set.of(SystemRoleCodes.SUPER_ADMINISTRATOR)
                );
                return new AuthenticatedPrincipal(
                        user.getId(),
                        user.getEmail(),
                        user.getFullName(),
                        PrincipalType.SUPER_ADMIN.name(),
                        claims.sessionId(),
                        null,
                        null,
                        Set.of(SystemRoleCodes.SUPER_ADMINISTRATOR),
                        platformPerms,
                        Set.of(),
                        Set.of(),
                        false
                );
            }
        }

        // Resolve company-scoped authorization for INTERNAL_USER (or SUPER_ADMIN only if they hold
        // an explicit ordinary membership in the requested non-platform company).
        UUID targetCompanyId = headerCompanyId != null ? headerCompanyId : claims.companyId();
        if (targetCompanyId == null) {
            return new AuthenticatedPrincipal(
                    user.getId(),
                    user.getEmail(),
                    user.getFullName(),
                    claims.actorType(),
                    claims.sessionId(),
                    null,
                    null,
                    Set.of(),
                    Set.of(),
                    Set.of(),
                    Set.of(),
                    false,
                    PrincipalType.INTERNAL_USER.name().equals(claims.actorType()) && user.isCompanyOwner()
            );
        }

        Optional<ResolvedMembershipAuthorization> membershipOpt =
                membershipService.findActiveMembership(user.getId(), targetCompanyId);
        if (membershipOpt.isEmpty()) {
            auditEventPublisher.recordImmediate(AuditEventRequest.denied(
                    targetCompanyId,
                    user.getId(),
                    claims.actorType(),
                    "CROSS_TENANT_ACCESS_DENIED",
                    "Company",
                    targetCompanyId,
                    ipAddress,
                    "Principal attempted request with unverified or inactive company membership"
            ));
            throw new ForbiddenException(
                    "COMPANY_ACCESS_DENIED",
                    "You do not have an active membership in the requested company"
            );
        }

        ResolvedMembershipAuthorization membership = membershipOpt.get();
        LocationScopeSnapshot scope = locationScopePort.resolveScope(
                membership.companyId(),
                membership.membershipId(),
                membership.roleCodes()
        );

        return new AuthenticatedPrincipal(
                user.getId(),
                user.getEmail(),
                user.getFullName(),
                PrincipalType.INTERNAL_USER.name(),
                claims.sessionId(),
                membership.companyId(),
                membership.membershipId(),
                membership.roleCodes(),
                membership.permissionCodes(),
                scope.allowedBranchIds(),
                scope.allowedWarehouseIds(),
                scope.companyWideAccess(),
                !PrincipalType.SUPER_ADMIN.name().equals(claims.actorType()) && user.isCompanyOwner()
        );
    }

    private AuthenticatedPrincipal resolveCustomerPortalPrincipal(
            JwtTokenService.ParsedAccessToken claims,
            String requestUri,
            String ipAddress
    ) {
        CustomerPrincipalLookup lookup = customerPrincipalLookupProvider.getIfAvailable();
        if (lookup == null) {
            throw new UnauthorizedException("CUSTOMER_AUTH_UNAVAILABLE", "Customer portal authentication is unavailable");
        }
        CustomerPrincipalLookup.CustomerPrincipalStatus customer = lookup
                .findActiveCustomerAccount(claims.principalId())
                .orElseThrow(() -> new UnauthorizedException("INVALID_TOKEN", "Customer account no longer exists"));
        if (!customer.active()) {
            throw new ForbiddenException("ACCOUNT_DISABLED", "Customer portal account is not active");
        }

        if (requestUri != null && !requestUri.startsWith(ApiPaths.CUSTOMER_PORTAL_BASE)) {
            auditEventPublisher.recordImmediate(AuditEventRequest.denied(
                    null,
                    customer.customerAccountId(),
                    PrincipalType.CUSTOMER_PORTAL.name(),
                    "CUSTOMER_PORTAL_BOUNDARY_VIOLATION",
                    "Endpoint",
                    null,
                    ipAddress,
                    "Customer portal principal attempted to access internal endpoint: " + requestUri
            ));
        }

        return new AuthenticatedPrincipal(
                customer.customerAccountId(),
                customer.email(),
                customer.fullName(),
                PrincipalType.CUSTOMER_PORTAL.name(),
                claims.sessionId(),
                null,
                null,
                Set.of(SystemRoleCodes.CUSTOMER),
                Set.of(),
                Set.of(),
                Set.of(),
                false
        );
    }
}

