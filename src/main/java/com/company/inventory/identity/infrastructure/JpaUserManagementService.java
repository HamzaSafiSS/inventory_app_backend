package com.company.inventory.identity.infrastructure;

import com.company.inventory.audit.application.AuditEventPublisher;
import com.company.inventory.audit.application.AuditEventRequest;
import com.company.inventory.common.api.PagedResponse;
import com.company.inventory.common.application.security.AuthenticatedPrincipal;
import com.company.inventory.common.exception.BadRequestException;
import com.company.inventory.common.exception.BusinessRuleException;
import com.company.inventory.common.exception.ConflictException;
import com.company.inventory.common.exception.ForbiddenException;
import com.company.inventory.common.exception.ResourceNotFoundException;
import com.company.inventory.identity.application.AccountActivationPort;
import com.company.inventory.identity.application.AuthNotificationPort;
import com.company.inventory.identity.application.PasswordSecurityPort;
import com.company.inventory.identity.application.UserManagementService;
import com.company.inventory.identity.domain.AccountStatus;
import com.company.inventory.identity.domain.PlatformAssignmentStatus;
import com.company.inventory.identity.domain.PrincipalType;
import com.company.inventory.identity.domain.UserEntity;
import com.company.inventory.organization.application.LocationAssignmentSpec;
import com.company.inventory.organization.application.LocationScopePort;
import com.company.inventory.tenant.application.CompanyManagementPort;
import com.company.inventory.tenant.application.CompanyMembershipView;
import com.company.inventory.tenant.application.MembershipService;
import com.company.inventory.tenant.application.ResolvedMembershipAuthorization;
import com.company.inventory.tenant.application.SystemRoleCodes;
import com.company.inventory.tenant.application.TenantContextPort;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
class JpaUserManagementService implements UserManagementService {

    private final UserRepository userRepository;
    private final PlatformRoleAssignmentRepository platformRoleAssignmentRepository;
    private final MembershipService membershipService;
    private final CompanyManagementPort companyManagementPort;
    private final LocationScopePort locationScopePort;
    private final PasswordSecurityPort passwordSecurityPort;
    private final AccountActivationPort accountActivationPort;
    private final AuthNotificationPort authNotificationPort;
    private final TenantContextPort tenantContextPort;
    private final AuditEventPublisher auditEventPublisher;

    JpaUserManagementService(
            UserRepository userRepository,
            PlatformRoleAssignmentRepository platformRoleAssignmentRepository,
            MembershipService membershipService,
            CompanyManagementPort companyManagementPort,
            LocationScopePort locationScopePort,
            PasswordSecurityPort passwordSecurityPort,
            AccountActivationPort accountActivationPort,
            AuthNotificationPort authNotificationPort,
            TenantContextPort tenantContextPort,
            AuditEventPublisher auditEventPublisher
    ) {
        this.userRepository = userRepository;
        this.platformRoleAssignmentRepository = platformRoleAssignmentRepository;
        this.membershipService = membershipService;
        this.companyManagementPort = companyManagementPort;
        this.locationScopePort = locationScopePort;
        this.passwordSecurityPort = passwordSecurityPort;
        this.accountActivationPort = accountActivationPort;
        this.authNotificationPort = authNotificationPort;
        this.tenantContextPort = tenantContextPort;
        this.auditEventPublisher = auditEventPublisher;
    }

    @Override
    @Transactional(readOnly = true)
    public PagedResponse<CompanyUserView> listCompanyUsers(AuthenticatedPrincipal principal, Pageable pageable) {
        UUID companyId = requireActiveCompanyId(principal);
        tenantContextPort.applyTransactionTenantContext(companyId);

        PagedResponse<CompanyMembershipView> memberships =
                membershipService.listVisibleCompanyMemberships(companyId, principal.roles(), pageable);
        List<UUID> userIds = memberships.items().stream().map(CompanyMembershipView::userId).toList();
        Map<UUID, UserEntity> usersById = userIds.isEmpty()
                ? Map.of()
                : userRepository.findAllByIdIn(userIds).stream().collect(Collectors.toMap(UserEntity::getId, u -> u));

        List<CompanyUserView> views = memberships.items().stream()
                .map(m -> toCompanyUserView(usersById.get(m.userId()), m))
                .toList();

        Page<CompanyUserView> page = new PageImpl<>(views, pageable, memberships.totalElements());
        return PagedResponse.from(page);
    }

    @Override
    @Transactional
    public CompanyUserView createCompanyUser(
            AuthenticatedPrincipal principal,
            CreateCompanyUserCommand command,
            String ipAddress
    ) {
        UUID companyId = requireActiveCompanyId(principal);
        tenantContextPort.applyTransactionTenantContext(companyId);

        membershipService.validateAssignableRoleIds(
                companyId,
                command.roleIds(),
                false,
                principal.roles(),
                principal.permissions()
        );
        List<LocationAssignmentSpec> locationSpecs = command.locationAssignments() != null
                ? command.locationAssignments()
                : List.of();
        locationScopePort.validateLocationsBelongToCompany(companyId, locationSpecs);

        UserEntity user = resolveOrCreateCompanyUser(
                command.fullName(),
                command.email(),
                command.phoneNumber(),
                command.initialPassword(),
                command.sendActivationToken(),
                companyId
        );

        CompanyMembershipView membership = membershipService.provisionMembership(
                companyId,
                user.getId(),
                command.roleIds(),
                principal.principalId(),
                false,
                principal.roles(),
                principal.permissions(),
                ipAddress
        );
        locationScopePort.assignLocationsForMembership(
                companyId,
                membership.membershipId(),
                locationSpecs,
                principal.principalId(),
                ipAddress
        );

        auditEventPublisher.record(AuditEventRequest.success(
                companyId,
                principal.principalId(),
                principal.actorType(),
                "COMPANY_USER_CREATED",
                "User",
                user.getId(),
                null,
                Map.of("email", user.getEmail(), "roles", membership.roles()),
                ipAddress
        ));

        return toCompanyUserView(user, membership);
    }

    @Override
    @Transactional
    public CompanyUserView createCompanyAdministrator(
            AuthenticatedPrincipal principal,
            UUID companyId,
            CreateCompanyAdministratorCommand command,
            String ipAddress
    ) {
        ResolvedMembershipAuthorization ownerMembership = requireCompanyOwnerInCompany(principal, companyId, ipAddress);
        tenantContextPort.applyTransactionTenantContext(companyId);

        Set<UUID> adminRoleIds = membershipService.resolveCompanyRoleIdsByCodes(
                companyId,
                Set.of(SystemRoleCodes.COMPANY_ADMINISTRATOR)
        );

        UserEntity user = resolveOrCreateCompanyUser(
                command.fullName(),
                command.email(),
                command.phoneNumber(),
                command.initialPassword(),
                command.sendActivationToken(),
                companyId
        );

        CompanyMembershipView membership = membershipService.provisionMembership(
                companyId,
                user.getId(),
                adminRoleIds,
                principal.principalId(),
                false,
                ownerMembership.roleCodes(),
                ownerMembership.permissionCodes(),
                ipAddress
        );

        auditEventPublisher.record(AuditEventRequest.success(
                companyId,
                principal.principalId(),
                principal.actorType(),
                "COMPANY_ADMINISTRATOR_CREATED",
                "User",
                user.getId(),
                null,
                Map.of(
                        "email", user.getEmail(),
                        "roles", membership.roles(),
                        "targetCompanyId", companyId
                ),
                ipAddress
        ));

        return toCompanyUserView(user, membership);
    }

    @Override
    @Transactional(readOnly = true)
    public List<CompanyUserView> listCompanyAdministrators(AuthenticatedPrincipal principal, UUID companyId) {
        requireCompanyOwnerInCompany(principal, companyId, null);
        tenantContextPort.applyTransactionTenantContext(companyId);

        List<CompanyMembershipView> adminMemberships = new ArrayList<>();
        int pageNumber = 0;
        PagedResponse<CompanyMembershipView> page;
        do {
            page = membershipService.listCompanyMemberships(
                    companyId,
                    PageRequest.of(pageNumber, 100, Sort.by(Sort.Direction.ASC, "createdAt"))
            );
            for (CompanyMembershipView item : page.items()) {
                if (item.roles().contains(SystemRoleCodes.COMPANY_ADMINISTRATOR)) {
                    adminMemberships.add(item);
                }
            }
            pageNumber++;
        } while (pageNumber < page.totalPages());

        if (adminMemberships.isEmpty()) {
            return List.of();
        }
        List<UUID> userIds = adminMemberships.stream().map(CompanyMembershipView::userId).toList();
        Map<UUID, UserEntity> usersById = userRepository.findAllByIdIn(userIds).stream()
                .collect(Collectors.toMap(UserEntity::getId, u -> u));

        return adminMemberships.stream()
                .map(m -> toCompanyUserView(usersById.get(m.userId()), m))
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public CompanyUserView getCompanyUser(AuthenticatedPrincipal principal, UUID userId) {
        UUID companyId = requireActiveCompanyId(principal);
        tenantContextPort.applyTransactionTenantContext(companyId);

        // Enforce tenant boundary and role-hierarchy visibility
        CompanyMembershipView membership = membershipService.findUserMembershipInCompany(userId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("CompanyUser", userId));
        if (!SystemRoleCodes.canManageOrViewTargetRoles(principal.roles(), membership.roles())) {
            throw new ForbiddenException(
                    "USER_VISIBILITY_DENIED",
                    "You can only view users below your role in the company hierarchy"
            );
        }
        UserEntity user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("CompanyUser", userId));
        return toCompanyUserView(user, membership);
    }

    @Override
    @Transactional
    public CompanyUserView updateCompanyUser(
            AuthenticatedPrincipal principal,
            UUID userId,
            UpdateCompanyUserCommand command,
            String ipAddress
    ) {
        UUID companyId = requireActiveCompanyId(principal);
        tenantContextPort.applyTransactionTenantContext(companyId);

        CompanyMembershipView membership = membershipService.findUserMembershipInCompany(userId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("CompanyUser", userId));
        if (!SystemRoleCodes.canManageOrViewTargetRoles(principal.roles(), membership.roles())) {
            auditEventPublisher.recordImmediate(AuditEventRequest.denied(
                    companyId,
                    principal.principalId(),
                    principal.actorType(),
                    "PRIVILEGE_ESCALATION_ATTEMPT",
                    "User",
                    userId,
                    ipAddress,
                    "Actor attempted to modify user not below their role in the hierarchy"
            ));
            throw new ForbiddenException(
                    "PRIVILEGE_ESCALATION_DENIED",
                    "You can only manage users below your role in the company hierarchy"
            );
        }
        UserEntity user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("CompanyUser", userId));

        if (command.fullName() != null || command.phoneNumber() != null) {
            user.updateProfile(command.fullName(), command.phoneNumber());
            user = userRepository.save(user);
        }

        if (command.membershipStatus() != null && !command.membershipStatus().isBlank()) {
            String normalizedStatus = command.membershipStatus().trim().toUpperCase(Locale.ROOT);
            if ("ACTIVE".equals(normalizedStatus)) {
                membership = membershipService.activateMembership(
                        companyId, membership.membershipId(), principal.principalId(), principal.roles(), ipAddress
                );
            } else if ("INACTIVE".equals(normalizedStatus)) {
                membership = membershipService.deactivateMembership(
                        companyId, membership.membershipId(), principal.principalId(), principal.roles(), ipAddress
                );
            } else {
                throw new BadRequestException(
                        "INVALID_MEMBERSHIP_STATUS",
                        "Supported membershipStatus updates are ACTIVE or INACTIVE"
                );
            }
        }

        auditEventPublisher.record(AuditEventRequest.success(
                companyId,
                principal.principalId(),
                principal.actorType(),
                "COMPANY_USER_UPDATED",
                "User",
                userId,
                null,
                Map.of("membershipStatus", membership.status()),
                ipAddress
        ));

        return toCompanyUserView(user, membership);
    }

    private CompanyUserView toCompanyUserView(UserEntity user, CompanyMembershipView membership) {
        return new CompanyUserView(
                membership.userId(),
                membership.membershipId(),
                membership.companyId(),
                user != null ? user.getFullName() : null,
                user != null ? user.getEmail() : null,
                user != null ? user.getPhoneNumber() : null,
                user != null ? user.getAccountStatus().name() : null,
                membership.status(),
                membership.roles(),
                user != null ? user.getLastLoginAt() : null
        );
    }

    private ResolvedMembershipAuthorization requireCompanyOwnerInCompany(
            AuthenticatedPrincipal principal,
            UUID companyId,
            String ipAddress
    ) {
        if (principal == null
                || !PrincipalType.INTERNAL_USER.name().equals(principal.actorType())
                || !principal.companyOwner()) {
            throw new ForbiddenException(
                    "COMPANY_OWNER_REQUIRED",
                    "Only a registered Company Owner may manage Company Administrators"
            );
        }
        if (companyId == null) {
            throw new BadRequestException("COMPANY_ID_REQUIRED", "Target companyId is required");
        }
        companyManagementPort.requireActiveCompany(companyId);

        ResolvedMembershipAuthorization ownerMembership =
                membershipService.requireActiveMembership(principal.principalId(), companyId);
        if (!ownerMembership.roleCodes().contains(SystemRoleCodes.COMPANY_OWNER)) {
            if (ipAddress != null) {
                auditEventPublisher.recordImmediate(AuditEventRequest.denied(
                        companyId,
                        principal.principalId(),
                        principal.actorType(),
                        "PRIVILEGE_ESCALATION_ATTEMPT",
                        "CompanyAdministrator",
                        null,
                        ipAddress,
                        "Non-owner attempted to manage Company Administrators for company " + companyId
                ));
            }
            throw new ForbiddenException(
                    "COMPANY_OWNER_REQUIRED",
                    "Only an active Company Owner of this company may manage Company Administrators"
            );
        }
        return ownerMembership;
    }

    private UserEntity resolveOrCreateCompanyUser(
            String fullName,
            String rawEmail,
            String phoneNumber,
            String initialPassword,
            boolean sendActivationToken,
            UUID companyId
    ) {
        String email = rawEmail.trim().toLowerCase(Locale.ROOT);
        UserEntity user = userRepository.findByEmailIgnoreCase(email).orElse(null);

        if (user != null) {
            if (platformRoleAssignmentRepository.existsByUserIdAndStatus(
                    user.getId(), PlatformAssignmentStatus.ACTIVE)) {
                throw new BusinessRuleException(
                        "PLATFORM_USER_CANNOT_HOLD_COMPANY_ROLE",
                        "Platform administrators cannot be assigned to a company"
                );
            }
            if (user.getAccountStatus() == AccountStatus.DISABLED
                    || user.getAccountStatus() == AccountStatus.SUSPENDED) {
                throw new BusinessRuleException(
                        "ACCOUNT_NOT_ACTIVE",
                        "Target user account is disabled or suspended"
                );
            }
            if (membershipService.findUserMembershipInCompany(user.getId(), companyId).isPresent()) {
                throw new ConflictException(
                        "USER_ALREADY_IN_COMPANY",
                        "User already has a membership in this company"
                );
            }
            return user;
        }

        boolean sendActivation = sendActivationToken
                || initialPassword == null
                || initialPassword.isBlank();
        String passwordHash = (initialPassword != null && !initialPassword.isBlank())
                ? passwordSecurityPort.hashPassword(initialPassword)
                : null;
        AccountStatus status = sendActivation ? AccountStatus.PENDING_ACTIVATION : AccountStatus.ACTIVE;

        user = userRepository.save(new UserEntity(
                fullName.trim(),
                email,
                trimToNull(phoneNumber),
                passwordHash,
                status,
                !sendActivation
        ));

        if (sendActivation) {
            String token = accountActivationPort.createActivationToken(PrincipalType.INTERNAL_USER.name(), user.getId());
            authNotificationPort.sendAccountActivationToken(
                    PrincipalType.INTERNAL_USER.name(), user.getId(), user.getEmail(), token
            );
        }
        return user;
    }

    private UUID requireActiveCompanyId(AuthenticatedPrincipal principal) {
        if (principal == null || principal.activeCompanyId() == null) {
            throw new ForbiddenException("COMPANY_CONTEXT_REQUIRED", "An active company context is required");
        }
        return principal.activeCompanyId();
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
