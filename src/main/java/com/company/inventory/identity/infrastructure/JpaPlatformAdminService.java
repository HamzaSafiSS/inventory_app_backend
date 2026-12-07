package com.company.inventory.identity.infrastructure;

import com.company.inventory.audit.application.AuditEventPublisher;
import com.company.inventory.audit.application.AuditEventRequest;
import com.company.inventory.common.api.PagedResponse;
import com.company.inventory.common.application.security.AuthenticatedPrincipal;
import com.company.inventory.common.config.SecurityProperties;
import com.company.inventory.common.exception.BadRequestException;
import com.company.inventory.common.exception.ForbiddenException;
import com.company.inventory.common.exception.ResourceNotFoundException;
import com.company.inventory.common.exception.UnauthorizedException;
import com.company.inventory.identity.application.PasswordSecurityPort;
import com.company.inventory.identity.application.PlatformAdminService;
import com.company.inventory.identity.application.TokenSessionPort;
import com.company.inventory.identity.domain.AccountStatus;
import com.company.inventory.identity.domain.PlatformAssignmentStatus;
import com.company.inventory.identity.domain.PrincipalType;
import com.company.inventory.identity.domain.SuperAdminSupportGrantEntity;
import com.company.inventory.identity.domain.SupportGrantStatus;
import com.company.inventory.identity.domain.UserEntity;
import com.company.inventory.organization.application.LocationScopePort;
import com.company.inventory.tenant.application.CompanyManagementPort;
import com.company.inventory.tenant.application.CompanyView;
import com.company.inventory.tenant.application.MembershipService;
import com.company.inventory.tenant.application.TenantContextPort;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@Service
class JpaPlatformAdminService implements PlatformAdminService {

    private final UserRepository userRepository;
    private final PlatformRoleAssignmentRepository platformRoleAssignmentRepository;
    private final SuperAdminSupportGrantRepository supportGrantRepository;
    private final CompanyManagementPort companyManagementPort;
    private final MembershipService membershipService;
    private final LocationScopePort locationScopePort;
    private final PasswordSecurityPort passwordSecurityPort;
    private final TokenSessionPort tokenSessionPort;
    private final TenantContextPort tenantContextPort;
    private final AuditEventPublisher auditEventPublisher;
    private final SecurityProperties securityProperties;

    JpaPlatformAdminService(
            UserRepository userRepository,
            PlatformRoleAssignmentRepository platformRoleAssignmentRepository,
            SuperAdminSupportGrantRepository supportGrantRepository,
            CompanyManagementPort companyManagementPort,
            MembershipService membershipService,
            LocationScopePort locationScopePort,
            PasswordSecurityPort passwordSecurityPort,
            TokenSessionPort tokenSessionPort,
            TenantContextPort tenantContextPort,
            AuditEventPublisher auditEventPublisher,
            SecurityProperties securityProperties
    ) {
        this.userRepository = userRepository;
        this.platformRoleAssignmentRepository = platformRoleAssignmentRepository;
        this.supportGrantRepository = supportGrantRepository;
        this.companyManagementPort = companyManagementPort;
        this.membershipService = membershipService;
        this.locationScopePort = locationScopePort;
        this.passwordSecurityPort = passwordSecurityPort;
        this.tokenSessionPort = tokenSessionPort;
        this.tenantContextPort = tenantContextPort;
        this.auditEventPublisher = auditEventPublisher;
        this.securityProperties = securityProperties;
    }

    @Override
    @Transactional(readOnly = true)
    public PagedResponse<PlatformUserView> listPlatformUsers(String search, String status, Pageable pageable) {
        Specification<UserEntity> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (status != null && !status.isBlank()) {
                try {
                    AccountStatus parsed = AccountStatus.valueOf(status.trim().toUpperCase(Locale.ROOT));
                    predicates.add(cb.equal(root.get("accountStatus"), parsed));
                } catch (IllegalArgumentException ex) {
                    throw new BadRequestException("INVALID_ACCOUNT_STATUS", "Invalid accountStatus filter: " + status);
                }
            }
            if (search != null && !search.isBlank()) {
                String pattern = "%" + search.trim().toLowerCase(Locale.ROOT) + "%";
                predicates.add(cb.or(
                        cb.like(cb.lower(root.get("fullName")), pattern),
                        cb.like(cb.lower(root.get("email")), pattern)
                ));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };

        Page<PlatformUserView> page = userRepository.findAll(spec, pageable).map(u -> new PlatformUserView(
                u.getId(),
                u.getFullName(),
                u.getEmail(),
                u.getPhoneNumber(),
                u.getAccountStatus().name(),
                u.isEmailVerified(),
                platformRoleAssignmentRepository.existsByUserIdAndStatus(u.getId(), PlatformAssignmentStatus.ACTIVE),
                u.getLastLoginAt(),
                u.getCreatedAt()
        ));
        return PagedResponse.from(page);
    }

    @Override
    @Transactional
    public PlatformUserView updateUserStatus(
            AuthenticatedPrincipal principal,
            UUID targetUserId,
            UpdateUserStatusCommand command,
            String ipAddress
    ) {
        UserEntity user = userRepository.findById(targetUserId)
                .orElseThrow(() -> new ResourceNotFoundException("User", targetUserId));

        AccountStatus targetStatus;
        try {
            targetStatus = AccountStatus.valueOf(command.accountStatus().trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException("INVALID_ACCOUNT_STATUS", "Unsupported accountStatus: " + command.accountStatus());
        }

        if (user.getId().equals(principal.principalId()) && targetStatus != AccountStatus.ACTIVE) {
            throw new BadRequestException("SELF_LOCKOUT_FORBIDDEN", "Super Administrator cannot suspend or disable self");
        }

        String previousStatus = user.getAccountStatus().name();
        user.updateStatus(targetStatus);
        UserEntity saved = userRepository.save(user);

        if (targetStatus != AccountStatus.ACTIVE) {
            tokenSessionPort.revokeAllForPrincipal(PrincipalType.INTERNAL_USER.name(), saved.getId(), "ACCOUNT_" + targetStatus.name());
            tokenSessionPort.revokeAllForPrincipal(PrincipalType.SUPER_ADMIN.name(), saved.getId(), "ACCOUNT_" + targetStatus.name());
        }

        boolean isSuperAdmin = platformRoleAssignmentRepository
                .existsByUserIdAndStatus(saved.getId(), PlatformAssignmentStatus.ACTIVE);

        auditEventPublisher.record(AuditEventRequest.success(
                null,
                principal.principalId(),
                "SUPER_ADMIN",
                "PLATFORM_USER_STATUS_UPDATED",
                "User",
                saved.getId(),
                Map.of("accountStatus", previousStatus),
                Map.of("accountStatus", saved.getAccountStatus().name(), "reason", String.valueOf(command.reason())),
                ipAddress
        ));

        return new PlatformUserView(
                saved.getId(),
                saved.getFullName(),
                saved.getEmail(),
                saved.getPhoneNumber(),
                saved.getAccountStatus().name(),
                saved.isEmailVerified(),
                isSuperAdmin,
                saved.getLastLoginAt(),
                saved.getCreatedAt()
        );
    }

    @Override
    @Transactional
    public SupportAccessGrantView requestCompanySupportAccess(
            AuthenticatedPrincipal principal,
            UUID companyId,
            RequestSupportAccessCommand command,
            String ipAddress
    ) {
        UserEntity admin = userRepository.findById(principal.principalId())
                .orElseThrow(() -> new ResourceNotFoundException("User", principal.principalId()));

        if (!passwordSecurityPort.matches(command.currentPassword(), admin.getPasswordHash())) {
            auditEventPublisher.recordImmediate(AuditEventRequest.denied(
                    companyId,
                    principal.principalId(),
                    "SUPER_ADMIN",
                    "PLATFORM_SUPPORT_ACCESS_AUTH_FAILED",
                    "Company",
                    companyId,
                    ipAddress,
                    "Super Administrator password re-verification failed"
            ));
            throw new UnauthorizedException("INVALID_CREDENTIALS", "Current password verification failed");
        }

        CompanyView company = companyManagementPort.getCompany(companyId);
        Instant now = Instant.now();
        Instant expiresAt = now.plus(securityProperties.tokenTtl().superAdminSupportGrantMinutes(), ChronoUnit.MINUTES);

        SuperAdminSupportGrantEntity grant = supportGrantRepository.save(new SuperAdminSupportGrantEntity(
                principal.principalId(),
                company.id(),
                command.justification().trim(),
                now,
                expiresAt
        ));

        auditEventPublisher.record(AuditEventRequest.success(
                company.id(),
                principal.principalId(),
                "SUPER_ADMIN",
                "PLATFORM_SUPPORT_ACCESS_GRANTED",
                "SuperAdminSupportGrant",
                grant.getId(),
                null,
                Map.of("justification", grant.getJustification(), "expiresAt", expiresAt.toString()),
                ipAddress
        ));

        return new SupportAccessGrantView(
                grant.getId(),
                grant.getSuperAdminUserId(),
                grant.getCompanyId(),
                grant.getJustification(),
                grant.getStatus().name(),
                grant.getGrantedAt(),
                grant.getExpiresAt()
        );
    }

    @Override
    @Transactional
    public void revokeCompanySupportAccess(AuthenticatedPrincipal principal, UUID grantId, String ipAddress) {
        SuperAdminSupportGrantEntity grant = supportGrantRepository.findById(grantId)
                .orElseThrow(() -> new ResourceNotFoundException("SuperAdminSupportGrant", grantId));
        if (!grant.getSuperAdminUserId().equals(principal.principalId())) {
            throw new ForbiddenException("FORBIDDEN", "Cannot revoke another administrator's support grant");
        }
        grant.revoke(Instant.now());
        supportGrantRepository.save(grant);

        auditEventPublisher.record(AuditEventRequest.success(
                grant.getCompanyId(),
                principal.principalId(),
                "SUPER_ADMIN",
                "PLATFORM_SUPPORT_ACCESS_REVOKED",
                "SuperAdminSupportGrant",
                grant.getId(),
                null,
                null,
                ipAddress
        ));
    }

    @Override
    @Transactional
    public PlatformCompanyOverviewView getJustifiedCompanyOverview(
            AuthenticatedPrincipal principal,
            UUID companyId,
            String ipAddress
    ) {
        Instant now = Instant.now();
        SuperAdminSupportGrantEntity grant = supportGrantRepository
                .findFirstBySuperAdminUserIdAndCompanyIdAndStatusAndExpiresAtAfterOrderByGrantedAtDesc(
                        principal.principalId(),
                        companyId,
                        SupportGrantStatus.ACTIVE,
                        now
                )
                .orElse(null);

        if (grant == null) {
            auditEventPublisher.recordImmediate(AuditEventRequest.denied(
                    companyId,
                    principal.principalId(),
                    "SUPER_ADMIN",
                    "PLATFORM_COMPANY_ACCESS_DENIED_UNJUSTIFIED",
                    "Company",
                    companyId,
                    ipAddress,
                    "Attempted to access company overview without an active justified support grant"
            ));
            throw new ForbiddenException(
                    "SUPPORT_ACCESS_JUSTIFICATION_REQUIRED",
                    "An active justified support grant is required to access company operational data"
            );
        }

        tenantContextPort.applyTransactionRlsScope("PLATFORM_ADMIN");
        tenantContextPort.applyTransactionTenantContext(companyId);

        CompanyView company = companyManagementPort.getCompany(companyId);
        LocationScopePort.OrganizationSummaryView orgSummary = locationScopePort.getCompanyOrganizationSummary(companyId);
        long membershipCount = membershipService.listCompanyMemberships(companyId, PageRequest.of(0, 1)).totalElements();

        auditEventPublisher.record(AuditEventRequest.success(
                companyId,
                principal.principalId(),
                "SUPER_ADMIN",
                "PLATFORM_COMPANY_DATA_ACCESSED",
                "Company",
                companyId,
                null,
                Map.of("supportGrantId", grant.getId().toString(), "justification", grant.getJustification()),
                ipAddress
        ));

        return new PlatformCompanyOverviewView(
                company,
                orgSummary.branchCount(),
                orgSummary.warehouseCount(),
                membershipCount,
                grant.getId()
        );
    }
}

