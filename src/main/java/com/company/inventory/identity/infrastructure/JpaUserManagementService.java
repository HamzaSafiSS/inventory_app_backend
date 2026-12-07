package com.company.inventory.identity.infrastructure;

import com.company.inventory.audit.application.AuditEventPublisher;
import com.company.inventory.audit.application.AuditEventRequest;
import com.company.inventory.common.api.PagedResponse;
import com.company.inventory.common.application.security.AuthenticatedPrincipal;
import com.company.inventory.common.exception.BadRequestException;
import com.company.inventory.common.exception.ConflictException;
import com.company.inventory.common.exception.ForbiddenException;
import com.company.inventory.common.exception.ResourceNotFoundException;
import com.company.inventory.identity.application.AccountActivationPort;
import com.company.inventory.identity.application.AuthNotificationPort;
import com.company.inventory.identity.application.PasswordSecurityPort;
import com.company.inventory.identity.application.UserManagementService;
import com.company.inventory.identity.domain.AccountStatus;
import com.company.inventory.identity.domain.PrincipalType;
import com.company.inventory.identity.domain.UserEntity;
import com.company.inventory.organization.application.LocationAssignmentSpec;
import com.company.inventory.organization.application.LocationScopePort;
import com.company.inventory.tenant.application.CompanyMembershipView;
import com.company.inventory.tenant.application.MembershipService;
import com.company.inventory.tenant.application.TenantContextPort;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
class JpaUserManagementService implements UserManagementService {

    private final UserRepository userRepository;
    private final MembershipService membershipService;
    private final LocationScopePort locationScopePort;
    private final PasswordSecurityPort passwordSecurityPort;
    private final AccountActivationPort accountActivationPort;
    private final AuthNotificationPort authNotificationPort;
    private final TenantContextPort tenantContextPort;
    private final AuditEventPublisher auditEventPublisher;

    JpaUserManagementService(
            UserRepository userRepository,
            MembershipService membershipService,
            LocationScopePort locationScopePort,
            PasswordSecurityPort passwordSecurityPort,
            AccountActivationPort accountActivationPort,
            AuthNotificationPort authNotificationPort,
            TenantContextPort tenantContextPort,
            AuditEventPublisher auditEventPublisher
    ) {
        this.userRepository = userRepository;
        this.membershipService = membershipService;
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

        PagedResponse<CompanyMembershipView> memberships = membershipService.listCompanyMemberships(companyId, pageable);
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

        String email = command.email().trim().toLowerCase(Locale.ROOT);
        UserEntity user = userRepository.findByEmailIgnoreCase(email).orElse(null);

        if (user != null) {
            if (membershipService.findUserMembershipInCompany(user.getId(), companyId).isPresent()) {
                throw new ConflictException("USER_ALREADY_IN_COMPANY", "User already has a membership in this company");
            }
        } else {
            boolean sendActivation = command.sendActivationToken()
                    || command.initialPassword() == null
                    || command.initialPassword().isBlank();
            String passwordHash = (command.initialPassword() != null && !command.initialPassword().isBlank())
                    ? passwordSecurityPort.hashPassword(command.initialPassword())
                    : null;
            AccountStatus status = sendActivation ? AccountStatus.PENDING_ACTIVATION : AccountStatus.ACTIVE;

            user = userRepository.save(new UserEntity(
                    command.fullName().trim(),
                    email,
                    trimToNull(command.phoneNumber()),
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
        }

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
    @Transactional(readOnly = true)
    public CompanyUserView getCompanyUser(AuthenticatedPrincipal principal, UUID userId) {
        UUID companyId = requireActiveCompanyId(principal);
        tenantContextPort.applyTransactionTenantContext(companyId);

        // Enforce tenant boundary: user must belong to the active company
        CompanyMembershipView membership = membershipService.findUserMembershipInCompany(userId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("CompanyUser", userId));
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
                        companyId, membership.membershipId(), principal.principalId(), ipAddress
                );
            } else if ("INACTIVE".equals(normalizedStatus)) {
                membership = membershipService.deactivateMembership(
                        companyId, membership.membershipId(), principal.principalId(), ipAddress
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
