package com.company.inventory.identity.infrastructure;

import com.company.inventory.audit.application.AuditEventPublisher;
import com.company.inventory.audit.application.AuditEventRequest;
import com.company.inventory.common.application.security.AuthenticatedPrincipal;
import com.company.inventory.common.config.SecurityProperties;
import com.company.inventory.common.exception.BadRequestException;
import com.company.inventory.common.exception.ConflictException;
import com.company.inventory.common.exception.ForbiddenException;
import com.company.inventory.common.exception.ResourceNotFoundException;
import com.company.inventory.common.exception.UnauthorizedException;
import com.company.inventory.identity.application.AuthNotificationPort;
import com.company.inventory.identity.application.AuthRateLimitPort;
import com.company.inventory.identity.application.EmployeeInvitationService;
import com.company.inventory.identity.application.PasswordSecurityPort;
import com.company.inventory.identity.application.TokenSessionPort;
import com.company.inventory.identity.domain.AccountStatus;
import com.company.inventory.identity.domain.EmployeeInvitationEntity;
import com.company.inventory.identity.domain.EmployeeInvitationLocationEntity;
import com.company.inventory.identity.domain.EmployeeInvitationRoleEntity;
import com.company.inventory.identity.domain.InvitationStatus;
import com.company.inventory.identity.domain.UserEntity;
import com.company.inventory.organization.application.LocationAssignmentSpec;
import com.company.inventory.organization.application.LocationScopePort;
import com.company.inventory.tenant.application.CompanyMembershipView;
import com.company.inventory.tenant.application.MembershipService;
import com.company.inventory.tenant.application.TenantContextPort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
class JpaEmployeeInvitationService implements EmployeeInvitationService {

    private final EmployeeInvitationRepository invitationRepository;
    private final EmployeeInvitationRoleRepository invitationRoleRepository;
    private final EmployeeInvitationLocationRepository invitationLocationRepository;
    private final UserRepository userRepository;
    private final MembershipService membershipService;
    private final LocationScopePort locationScopePort;
    private final TokenSessionPort tokenSessionPort;
    private final PasswordSecurityPort passwordSecurityPort;
    private final AuthRateLimitPort authRateLimitPort;
    private final AuthNotificationPort authNotificationPort;
    private final TenantContextPort tenantContextPort;
    private final AuditEventPublisher auditEventPublisher;
    private final SecurityProperties securityProperties;

    JpaEmployeeInvitationService(
            EmployeeInvitationRepository invitationRepository,
            EmployeeInvitationRoleRepository invitationRoleRepository,
            EmployeeInvitationLocationRepository invitationLocationRepository,
            UserRepository userRepository,
            MembershipService membershipService,
            LocationScopePort locationScopePort,
            TokenSessionPort tokenSessionPort,
            PasswordSecurityPort passwordSecurityPort,
            AuthRateLimitPort authRateLimitPort,
            AuthNotificationPort authNotificationPort,
            TenantContextPort tenantContextPort,
            AuditEventPublisher auditEventPublisher,
            SecurityProperties securityProperties
    ) {
        this.invitationRepository = invitationRepository;
        this.invitationRoleRepository = invitationRoleRepository;
        this.invitationLocationRepository = invitationLocationRepository;
        this.userRepository = userRepository;
        this.membershipService = membershipService;
        this.locationScopePort = locationScopePort;
        this.tokenSessionPort = tokenSessionPort;
        this.passwordSecurityPort = passwordSecurityPort;
        this.authRateLimitPort = authRateLimitPort;
        this.authNotificationPort = authNotificationPort;
        this.tenantContextPort = tenantContextPort;
        this.auditEventPublisher = auditEventPublisher;
        this.securityProperties = securityProperties;
    }

    @Override
    @Transactional
    public InvitationView inviteEmployee(
            AuthenticatedPrincipal principal,
            InviteEmployeeCommand command,
            String ipAddress
    ) {
        UUID companyId = requireActiveCompanyId(principal);
        tenantContextPort.applyTransactionTenantContext(companyId);

        String email = command.email().trim().toLowerCase(Locale.ROOT);
        UserEntity existingUser = userRepository.findByEmailIgnoreCase(email).orElse(null);
        if (existingUser != null && membershipService.hasActiveMembershipInCompany(existingUser.getId(), companyId)) {
            throw new ConflictException("ALREADY_COMPANY_MEMBER", "User already holds an active membership in this company");
        }
        if (invitationRepository.existsPendingInvitation(companyId, email, InvitationStatus.PENDING)) {
            throw new ConflictException("PENDING_INVITATION_EXISTS", "A pending invitation already exists for this email");
        }

        // Enforce anti-privilege-escalation and company-scoped role/location validation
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

        String rawToken = tokenSessionPort.generateOpaqueToken();
        String tokenHash = tokenSessionPort.sha256Hex(rawToken);
        Instant expiresAt = Instant.now().plus(
                securityProperties.tokenTtl().employeeInvitationMinutes(), ChronoUnit.MINUTES
        );

        EmployeeInvitationEntity saved = invitationRepository.save(new EmployeeInvitationEntity(
                companyId,
                email,
                trimToNull(command.fullName()),
                principal.principalId(),
                existingUser != null ? existingUser.getId() : null,
                tokenHash,
                expiresAt
        ));

        for (UUID roleId : command.roleIds()) {
            invitationRoleRepository.save(new EmployeeInvitationRoleEntity(companyId, saved.getId(), roleId));
        }
        for (LocationAssignmentSpec spec : locationSpecs) {
            invitationLocationRepository.save(new EmployeeInvitationLocationEntity(
                    companyId,
                    saved.getId(),
                    spec.branchId(),
                    spec.warehouseId(),
                    spec.assignmentType().trim().toUpperCase(Locale.ROOT)
            ));
        }

        authNotificationPort.sendEmployeeInvitationToken(companyId, saved.getId(), email, rawToken);
        auditEventPublisher.record(AuditEventRequest.success(
                companyId,
                principal.principalId(),
                principal.actorType(),
                "EMPLOYEE_INVITED",
                "EmployeeInvitation",
                saved.getId(),
                null,
                Map.of("invitedEmail", email, "roleCount", command.roleIds().size()),
                ipAddress
        ));

        return new InvitationView(
                saved.getId(),
                saved.getCompanyId(),
                saved.getInvitedEmail(),
                saved.getInvitedFullName(),
                saved.getStatus().name(),
                Set.copyOf(command.roleIds()),
                locationSpecs,
                saved.getExpiresAt(),
                saved.getAcceptedAt(),
                saved.getCreatedAt()
        );
    }

    @Override
    @Transactional(readOnly = true)
    public List<InvitationView> listCompanyInvitations(AuthenticatedPrincipal principal) {
        UUID companyId = requireActiveCompanyId(principal);
        tenantContextPort.applyTransactionTenantContext(companyId);

        List<EmployeeInvitationEntity> invitations = invitationRepository.findAllByCompanyIdOrderByCreatedAtDesc(companyId);
        if (invitations.isEmpty()) {
            return List.of();
        }
        List<UUID> ids = invitations.stream().map(EmployeeInvitationEntity::getId).toList();

        Map<UUID, Set<UUID>> rolesByInv = new LinkedHashMap<>();
        for (EmployeeInvitationRoleEntity role : invitationRoleRepository.findAllByCompanyIdAndInvitationIdIn(companyId, ids)) {
            rolesByInv.computeIfAbsent(role.getInvitationId(), _ -> new LinkedHashSet<>()).add(role.getRoleId());
        }

        Map<UUID, List<LocationAssignmentSpec>> locsByInv = new LinkedHashMap<>();
        for (EmployeeInvitationLocationEntity loc : invitationLocationRepository.findAllByCompanyIdAndInvitationIdIn(companyId, ids)) {
            locsByInv.computeIfAbsent(loc.getInvitationId(), _ -> new java.util.ArrayList<>())
                    .add(new LocationAssignmentSpec(loc.getAssignmentType(), loc.getBranchId(), loc.getWarehouseId()));
        }

        return invitations.stream()
                .map(inv -> new InvitationView(
                        inv.getId(),
                        inv.getCompanyId(),
                        inv.getInvitedEmail(),
                        inv.getInvitedFullName(),
                        inv.getStatus().name(),
                        Set.copyOf(rolesByInv.getOrDefault(inv.getId(), Set.of())),
                        List.copyOf(locsByInv.getOrDefault(inv.getId(), List.of())),
                        inv.getExpiresAt(),
                        inv.getAcceptedAt(),
                        inv.getCreatedAt()
                ))
                .toList();
    }

    @Override
    @Transactional
    public void revokeInvitation(AuthenticatedPrincipal principal, UUID invitationId, String ipAddress) {
        UUID companyId = requireActiveCompanyId(principal);
        tenantContextPort.applyTransactionTenantContext(companyId);

        EmployeeInvitationEntity invitation = invitationRepository.findByIdAndCompanyId(invitationId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("EmployeeInvitation", invitationId));
        if (invitation.getStatus() != InvitationStatus.PENDING) {
            throw new BadRequestException("INVITATION_NOT_PENDING", "Only pending invitations can be revoked");
        }
        invitation.revoke(Instant.now());
        invitationRepository.save(invitation);

        auditEventPublisher.record(AuditEventRequest.success(
                companyId,
                principal.principalId(),
                principal.actorType(),
                "EMPLOYEE_INVITATION_REVOKED",
                "EmployeeInvitation",
                invitation.getId(),
                null,
                null,
                ipAddress
        ));
    }

    @Override
    @Transactional
    public AcceptInvitationResult acceptInvitation(AcceptInvitationCommand command, String ipAddress) {
        authRateLimitPort.checkAndIncrement(
                "INVITE_ACCEPT_IP:" + ipAddress,
                securityProperties.rateLimit().authRequestsPerMinutePerIp(),
                60L
        );

        tenantContextPort.applyTransactionRlsScope("INVITATION_ACCEPT");
        String tokenHash = tokenSessionPort.sha256Hex(command.token().trim());
        Instant now = Instant.now();

        EmployeeInvitationEntity invitation = invitationRepository.findByTokenHashForUpdate(tokenHash)
                .orElseThrow(() -> new BadRequestException(
                        "INVALID_INVITATION",
                        "Invitation token is invalid or has already been used"
                ));

        if (invitation.getStatus() != InvitationStatus.PENDING) {
            throw new BadRequestException("INVALID_INVITATION", "Invitation token is no longer active");
        }
        if (!invitation.getExpiresAt().isAfter(now)) {
            invitation.markExpired();
            invitationRepository.save(invitation);
            throw new BadRequestException("INVITATION_EXPIRED", "Invitation has expired");
        }

        UUID companyId = invitation.getCompanyId();
        tenantContextPort.applyTransactionTenantContext(companyId);

        UserEntity user = userRepository.findByEmailIgnoreCase(invitation.getInvitedEmail()).orElse(null);
        if (user == null) {
            String fullName = command.fullName() != null && !command.fullName().isBlank()
                    ? command.fullName().trim()
                    : invitation.getInvitedFullName();
            if (fullName == null || fullName.isBlank()) {
                throw new BadRequestException("FULL_NAME_REQUIRED", "Full name is required to create your account");
            }
            if (command.password() == null || command.password().isBlank()) {
                throw new BadRequestException("PASSWORD_REQUIRED", "Password is required to activate your account");
            }
            String passwordHash = passwordSecurityPort.hashPassword(command.password());
            user = userRepository.save(new UserEntity(
                    fullName,
                    invitation.getInvitedEmail(),
                    null,
                    passwordHash,
                    AccountStatus.ACTIVE,
                    true
            ));
        } else if (user.getAccountStatus() == AccountStatus.DISABLED || user.getAccountStatus() == AccountStatus.SUSPENDED) {
            throw new ForbiddenException("ACCOUNT_DISABLED", "This user account is disabled or suspended");
        } else if (user.getAccountStatus() == AccountStatus.PENDING_ACTIVATION && user.getPasswordHash() == null) {
            if (command.password() == null || command.password().isBlank()) {
                throw new BadRequestException("PASSWORD_REQUIRED", "Password is required to activate your account");
            }
            String passwordHash = passwordSecurityPort.hashPassword(command.password());
            user.activateWithPassword(passwordHash, command.fullName(), now);
            user = userRepository.save(user);
        } else {
            // Existing active user with password: verify currentPassword so an invite link
            // cannot bypass authentication or overwrite an existing account's password.
            if (!passwordSecurityPort.matches(command.currentPassword(), user.getPasswordHash())) {
                throw new UnauthorizedException(
                        "EXISTING_ACCOUNT_PASSWORD_REQUIRED",
                        "Verify your existing account password to accept this company invitation"
                );
            }
        }

        Set<UUID> roleIds = invitationRoleRepository.findAllByCompanyIdAndInvitationId(companyId, invitation.getId())
                .stream()
                .map(EmployeeInvitationRoleEntity::getRoleId)
                .collect(Collectors.toCollection(LinkedHashSet::new));

        // Roles were validated at invitation creation; provisionMembership also re-validates company scope.
        CompanyMembershipView membership = membershipService.provisionMembership(
                companyId,
                user.getId(),
                roleIds,
                invitation.getInvitedByUserId(),
                true,
                Set.of(),
                Set.of(),
                ipAddress
        );

        List<LocationAssignmentSpec> locSpecs = invitationLocationRepository
                .findAllByCompanyIdAndInvitationId(companyId, invitation.getId())
                .stream()
                .map(l -> new LocationAssignmentSpec(l.getAssignmentType(), l.getBranchId(), l.getWarehouseId()))
                .toList();
        locationScopePort.assignLocationsForMembership(
                companyId,
                membership.membershipId(),
                locSpecs,
                invitation.getInvitedByUserId(),
                ipAddress
        );

        invitation.markAccepted(user.getId(), now);
        invitationRepository.save(invitation);

        auditEventPublisher.record(AuditEventRequest.success(
                companyId,
                user.getId(),
                "INTERNAL_USER",
                "EMPLOYEE_INVITATION_ACCEPTED",
                "EmployeeInvitation",
                invitation.getId(),
                null,
                Map.of("membershipId", membership.membershipId(), "roles", membership.roles()),
                ipAddress
        ));

        return new AcceptInvitationResult(
                user.getId(),
                companyId,
                membership.membershipId(),
                user.getEmail(),
                membership.roles()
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

