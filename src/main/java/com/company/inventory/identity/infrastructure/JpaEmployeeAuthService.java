package com.company.inventory.identity.infrastructure;

import com.company.inventory.audit.application.AuditEventPublisher;
import com.company.inventory.audit.application.AuditEventRequest;
import com.company.inventory.common.application.security.AuthenticatedPrincipal;
import com.company.inventory.common.config.SecurityProperties;
import com.company.inventory.common.exception.BadRequestException;
import com.company.inventory.common.exception.ConflictException;
import com.company.inventory.common.exception.ForbiddenException;
import com.company.inventory.common.exception.RateLimitExceededException;
import com.company.inventory.common.exception.ResourceNotFoundException;
import com.company.inventory.common.exception.UnauthorizedException;
import com.company.inventory.identity.application.AccountActivationPort;
import com.company.inventory.identity.application.AuthNotificationPort;
import com.company.inventory.identity.application.AuthRateLimitPort;
import com.company.inventory.identity.application.EmployeeAuthService;
import com.company.inventory.identity.application.PasswordResetPort;
import com.company.inventory.identity.application.PasswordSecurityPort;
import com.company.inventory.identity.application.TokenSessionPort;
import com.company.inventory.identity.domain.AccountStatus;
import com.company.inventory.identity.domain.PlatformAssignmentStatus;
import com.company.inventory.identity.domain.PrincipalType;
import com.company.inventory.identity.domain.UserEntity;
import com.company.inventory.organization.application.LocationScopePort;
import com.company.inventory.organization.application.LocationScopeSnapshot;
import com.company.inventory.tenant.application.ActiveCompanyContextView;
import com.company.inventory.tenant.application.MembershipService;
import com.company.inventory.tenant.application.MembershipSummaryView;
import com.company.inventory.tenant.application.ResolvedMembershipAuthorization;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Service
class JpaEmployeeAuthService implements EmployeeAuthService {

    private static final Set<String> INTERNAL_AND_PLATFORM_TYPES = Set.of(
            PrincipalType.INTERNAL_USER.name(),
            PrincipalType.SUPER_ADMIN.name()
    );

    private final UserRepository userRepository;
    private final PlatformRoleAssignmentRepository platformRoleAssignmentRepository;
    private final MembershipService membershipService;
    private final LocationScopePort locationScopePort;
    private final PasswordSecurityPort passwordSecurityPort;
    private final TokenSessionPort tokenSessionPort;
    private final AuthRateLimitPort authRateLimitPort;
    private final PasswordResetPort passwordResetPort;
    private final AccountActivationPort accountActivationPort;
    private final AuthNotificationPort authNotificationPort;
    private final SecurityStateMutationHelper mutationHelper;
    private final AuditEventPublisher auditEventPublisher;
    private final SecurityProperties securityProperties;

    JpaEmployeeAuthService(
            UserRepository userRepository,
            PlatformRoleAssignmentRepository platformRoleAssignmentRepository,
            MembershipService membershipService,
            LocationScopePort locationScopePort,
            PasswordSecurityPort passwordSecurityPort,
            TokenSessionPort tokenSessionPort,
            AuthRateLimitPort authRateLimitPort,
            PasswordResetPort passwordResetPort,
            AccountActivationPort accountActivationPort,
            AuthNotificationPort authNotificationPort,
            SecurityStateMutationHelper mutationHelper,
            AuditEventPublisher auditEventPublisher,
            SecurityProperties securityProperties
    ) {
        this.userRepository = userRepository;
        this.platformRoleAssignmentRepository = platformRoleAssignmentRepository;
        this.membershipService = membershipService;
        this.locationScopePort = locationScopePort;
        this.passwordSecurityPort = passwordSecurityPort;
        this.tokenSessionPort = tokenSessionPort;
        this.authRateLimitPort = authRateLimitPort;
        this.passwordResetPort = passwordResetPort;
        this.accountActivationPort = accountActivationPort;
        this.authNotificationPort = authNotificationPort;
        this.mutationHelper = mutationHelper;
        this.auditEventPublisher = auditEventPublisher;
        this.securityProperties = securityProperties;
    }

    @Override
    @Transactional
    public UserProfileView registerInternalUser(RegisterInternalUserCommand command, String ipAddress) {
        if (!securityProperties.allowInternalSelfRegistration()) {
            auditEventPublisher.recordImmediate(AuditEventRequest.denied(
                    null,
                    null,
                    "ANONYMOUS",
                    "INTERNAL_SELF_REGISTRATION_BLOCKED",
                    "User",
                    null,
                    ipAddress,
                    "Internal employee registration requires administrator invitation"
            ));
            throw new ForbiddenException(
                    "INTERNAL_SELF_REGISTRATION_DISABLED",
                    "Internal employee accounts require an administrator invitation"
            );
        }

        authRateLimitPort.checkAndIncrement(
                "INTERNAL_REG_IP:" + ipAddress,
                securityProperties.rateLimit().authRequestsPerMinutePerIp(),
                60L
        );

        String normalizedEmail = normalizeEmail(command.email());
        if (userRepository.existsByEmailIgnoreCase(normalizedEmail)) {
            throw new ConflictException("EMAIL_ALREADY_REGISTERED", "An account with this email already exists");
        }

        String passwordHash = passwordSecurityPort.hashPassword(command.password());
        UserEntity user = userRepository.save(new UserEntity(
                command.fullName().trim(),
                normalizedEmail,
                trimToNull(command.phoneNumber()),
                passwordHash,
                AccountStatus.PENDING_ACTIVATION,
                false
        ));

        String activationToken = accountActivationPort.createActivationToken(PrincipalType.INTERNAL_USER.name(), user.getId());
        authNotificationPort.sendAccountActivationToken(
                PrincipalType.INTERNAL_USER.name(), user.getId(), user.getEmail(), activationToken
        );

        auditEventPublisher.record(AuditEventRequest.success(
                null,
                user.getId(),
                "INTERNAL_USER",
                "INTERNAL_USER_REGISTERED_PENDING_ACTIVATION",
                "User",
                user.getId(),
                null,
                Map.of("email", user.getEmail(), "status", user.getAccountStatus().name()),
                ipAddress
        ));

        return toUserProfileView(user, PrincipalType.INTERNAL_USER.name());
    }

    @Override
    @Transactional
    public UserProfileView registerCompanyOwner(RegisterCompanyOwnerCommand command, String ipAddress) {
        authRateLimitPort.checkAndIncrement(
                "OWNER_REG_IP:" + ipAddress,
                securityProperties.rateLimit().authRequestsPerMinutePerIp(),
                60L
        );

        String normalizedEmail = normalizeEmail(command.email());
        if (userRepository.existsByEmailIgnoreCase(normalizedEmail)) {
            throw new ConflictException("EMAIL_ALREADY_REGISTERED", "An account with this email already exists");
        }

        String passwordHash = passwordSecurityPort.hashPassword(command.password());
        UserEntity user = userRepository.save(new UserEntity(
                command.fullName().trim(),
                normalizedEmail,
                trimToNull(command.phoneNumber()),
                passwordHash,
                AccountStatus.ACTIVE,
                true,
                true
        ));

        auditEventPublisher.record(AuditEventRequest.success(
                null,
                user.getId(),
                PrincipalType.INTERNAL_USER.name(),
                "COMPANY_OWNER_REGISTERED",
                "User",
                user.getId(),
                null,
                Map.of("email", user.getEmail(), "status", user.getAccountStatus().name(), "companyOwner", true),
                ipAddress
        ));

        return toUserProfileView(user, PrincipalType.INTERNAL_USER.name());
    }

    @Override
    @Transactional
    public AuthResult login(
            LoginCommand command,
            UUID requestedCompanyIdHeader,
            String ipAddress,
            String userAgent
    ) {
        authRateLimitPort.checkAndIncrement(
                "INTERNAL_LOGIN_IP:" + ipAddress,
                securityProperties.rateLimit().authRequestsPerMinutePerIp(),
                60L
        );

        String normalizedEmail = normalizeEmail(command.email());
        Instant now = Instant.now();

        UserEntity user = userRepository.findByEmailIgnoreCase(normalizedEmail).orElse(null);
        if (user == null) {
            passwordSecurityPort.verifyDummyPassword(command.password());
            auditEventPublisher.recordImmediate(AuditEventRequest.failure(
                    null,
                    null,
                    "ANONYMOUS",
                    "AUTH_LOGIN_FAILED",
                    "User",
                    null,
                    ipAddress,
                    "Unknown email or invalid credentials"
            ));
            throw new UnauthorizedException("INVALID_CREDENTIALS", "Invalid email or password");
        }

        if (user.isCurrentlyLocked(now)) {
            auditEventPublisher.recordImmediate(AuditEventRequest.denied(
                    null,
                    user.getId(),
                    "INTERNAL_USER",
                    "AUTH_LOGIN_BLOCKED_LOCKED",
                    "User",
                    user.getId(),
                    ipAddress,
                    "Account is temporarily locked"
            ));
            throw new RateLimitExceededException("Account is temporarily locked due to repeated failed login attempts");
        }

        if (!passwordSecurityPort.matches(command.password(), user.getPasswordHash())) {
            boolean lockedNow = mutationHelper.recordFailedInternalLoginAttempt(
                    user.getId(),
                    securityProperties.lockout().maxFailedAttempts(),
                    securityProperties.lockout().lockoutDurationMinutes(),
                    ipAddress
            );
            auditEventPublisher.recordImmediate(AuditEventRequest.failure(
                    null,
                    user.getId(),
                    "INTERNAL_USER",
                    "AUTH_LOGIN_FAILED",
                    "User",
                    user.getId(),
                    ipAddress,
                    "Invalid password"
            ));
            if (lockedNow) {
                throw new RateLimitExceededException("Account is temporarily locked due to repeated failed login attempts");
            }
            throw new UnauthorizedException("INVALID_CREDENTIALS", "Invalid email or password");
        }

        if (user.getAccountStatus() != AccountStatus.ACTIVE) {
            auditEventPublisher.recordImmediate(AuditEventRequest.denied(
                    null,
                    user.getId(),
                    "INTERNAL_USER",
                    "AUTH_LOGIN_FAILED_INACTIVE_ACCOUNT",
                    "User",
                    user.getId(),
                    ipAddress,
                    "Account status is " + user.getAccountStatus().name()
            ));
            throw new ForbiddenException("ACCOUNT_DISABLED", "User account is not active");
        }

        user.resetFailedLogins(now);
        userRepository.save(user);

        boolean isSuperAdmin = platformRoleAssignmentRepository
                .existsByUserIdAndStatus(user.getId(), PlatformAssignmentStatus.ACTIVE);
        PrincipalType principalType = isSuperAdmin ? PrincipalType.SUPER_ADMIN : PrincipalType.INTERNAL_USER;

        List<MembershipSummaryView> activeMemberships = membershipService.listActiveUserMemberships(user.getId());
        UUID requestedCompanyId = command.companyId() != null ? command.companyId() : requestedCompanyIdHeader;
        UUID activeCompanyId = resolveLoginCompanyId(
                user.getId(), principalType, requestedCompanyId, activeMemberships, ipAddress
        );

        TokenSessionPort.IssuedSessionTokens tokens = tokenSessionPort.issueNewSession(
                principalType.name(),
                user.getId(),
                user.getEmail(),
                user.getFullName(),
                activeCompanyId,
                ipAddress,
                userAgent
        );

        ActiveCompanyContextView activeCompany = buildCompanyContext(user.getId(), activeCompanyId);
        boolean requiresCompanySelection = principalType == PrincipalType.INTERNAL_USER
                && activeCompanyId == null
                && activeMemberships.size() > 1;

        auditEventPublisher.record(AuditEventRequest.success(
                activeCompanyId,
                user.getId(),
                principalType.name(),
                "AUTH_LOGIN_SUCCESS",
                "RefreshSession",
                tokens.sessionId(),
                null,
                Map.of("principalType", principalType.name()),
                ipAddress
        ));

        AuthTokenResponse body = new AuthTokenResponse(
                "Bearer",
                tokens.accessToken(),
                tokens.accessTokenExpiresInSeconds(),
                toUserProfileView(user, principalType.name()),
                activeCompany,
                activeMemberships,
                requiresCompanySelection
        );
        return new AuthResult(body, tokens.rawRefreshToken(), tokens.refreshTokenExpiresInSeconds());
    }

    @Override
    @Transactional
    public AuthResult refresh(
            String rawRefreshToken,
            UUID requestedCompanyIdHeader,
            String ipAddress,
            String userAgent
    ) {
        authRateLimitPort.checkAndIncrement(
                "INTERNAL_REFRESH_IP:" + ipAddress,
                securityProperties.rateLimit().authRequestsPerMinutePerIp(),
                60L
        );

        TokenSessionPort.RotatedSessionTokens rotated = tokenSessionPort.rotateRefreshSession(
                INTERNAL_AND_PLATFORM_TYPES,
                rawRefreshToken,
                ipAddress,
                userAgent,
                (userId, sessionCompanyId) -> {
                    UserEntity user = userRepository.findById(userId)
                            .orElseThrow(() -> new UnauthorizedException("INVALID_TOKEN", "User account no longer exists"));
                    if (user.getAccountStatus() != AccountStatus.ACTIVE) {
                        throw new ForbiddenException("ACCOUNT_DISABLED", "User account is not active");
                    }
                    if (sessionCompanyId != null && !membershipService.hasActiveMembershipInCompany(userId, sessionCompanyId)) {
                        throw new ForbiddenException("MEMBERSHIP_INACTIVE", "Company membership is no longer active");
                    }
                }
        );

        UserEntity user = userRepository.findById(rotated.principalId())
                .orElseThrow(() -> new UnauthorizedException("INVALID_TOKEN", "User account no longer exists"));

        UUID effectiveCompanyId = rotated.activeCompanyId();
        if (requestedCompanyIdHeader != null && !requestedCompanyIdHeader.equals(effectiveCompanyId)) {
            if (!membershipService.hasActiveMembershipInCompany(user.getId(), requestedCompanyIdHeader)) {
                auditEventPublisher.recordImmediate(AuditEventRequest.denied(
                        requestedCompanyIdHeader,
                        user.getId(),
                        rotated.principalType(),
                        "CROSS_TENANT_ACCESS_DENIED",
                        "Company",
                        requestedCompanyIdHeader,
                        ipAddress,
                        "Refresh attempted with unauthorized X-Company-Id"
                ));
                throw new ForbiddenException("COMPANY_ACCESS_DENIED", "You do not have an active membership in this company");
            }
            effectiveCompanyId = requestedCompanyIdHeader;
            tokenSessionPort.updateSessionActiveCompany(rotated.newSessionId(), user.getId(), effectiveCompanyId);
        }

        String accessToken = tokenSessionPort.issueAccessToken(
                rotated.principalType(),
                user.getId(),
                user.getEmail(),
                user.getFullName(),
                rotated.newSessionId(),
                effectiveCompanyId
        );

        List<MembershipSummaryView> activeMemberships = membershipService.listActiveUserMemberships(user.getId());
        ActiveCompanyContextView activeCompany = buildCompanyContext(user.getId(), effectiveCompanyId);

        auditEventPublisher.record(AuditEventRequest.success(
                effectiveCompanyId,
                user.getId(),
                rotated.principalType(),
                "AUTH_TOKEN_REFRESHED",
                "RefreshSession",
                rotated.newSessionId(),
                null,
                null,
                ipAddress
        ));

        AuthTokenResponse body = new AuthTokenResponse(
                "Bearer",
                accessToken,
                rotated.accessTokenExpiresInSeconds(),
                toUserProfileView(user, rotated.principalType()),
                activeCompany,
                activeMemberships,
                PrincipalType.INTERNAL_USER.name().equals(rotated.principalType())
                        && effectiveCompanyId == null
                        && activeMemberships.size() > 1
        );
        return new AuthResult(body, rotated.rawRefreshToken(), rotated.refreshTokenExpiresInSeconds());
    }

    @Override
    @Transactional
    public void logout(String rawRefreshToken, AuthenticatedPrincipal principal, String ipAddress) {
        tokenSessionPort.revokeByRawRefreshToken(INTERNAL_AND_PLATFORM_TYPES, rawRefreshToken, "USER_LOGOUT");
        if (principal != null && principal.sessionId() != null) {
            tokenSessionPort.revokeSessionById(
                    principal.actorType(),
                    principal.principalId(),
                    principal.sessionId(),
                    "USER_LOGOUT",
                    ipAddress
            );
        }
        auditEventPublisher.record(AuditEventRequest.success(
                principal != null ? principal.activeCompanyId() : null,
                principal != null ? principal.principalId() : null,
                principal != null ? principal.actorType() : "ANONYMOUS",
                "AUTH_LOGOUT",
                "RefreshSession",
                principal != null ? principal.sessionId() : null,
                null,
                null,
                ipAddress
        ));
    }

    @Override
    @Transactional
    public void logoutAll(AuthenticatedPrincipal principal, String ipAddress) {
        requireInternalOrPlatformPrincipal(principal);
        tokenSessionPort.revokeAllForPrincipal(principal.actorType(), principal.principalId(), "USER_LOGOUT_ALL");
        auditEventPublisher.record(AuditEventRequest.success(
                principal.activeCompanyId(),
                principal.principalId(),
                principal.actorType(),
                "AUTH_LOGOUT_ALL",
                "User",
                principal.principalId(),
                null,
                null,
                ipAddress
        ));
    }

    @Override
    @Transactional
    public void forgotPassword(ForgotPasswordCommand command, String ipAddress) {
        authRateLimitPort.checkAndIncrement(
                "INTERNAL_FORGOT_PWD_IP:" + ipAddress,
                securityProperties.rateLimit().recoveryRequestsPerWindow(),
                securityProperties.rateLimit().recoveryWindowMinutes() * 60L
        );

        String normalizedEmail = normalizeEmail(command.email());
        authRateLimitPort.checkAndIncrement(
                "INTERNAL_FORGOT_PWD_EMAIL:" + normalizedEmail,
                securityProperties.rateLimit().recoveryRequestsPerWindow(),
                securityProperties.rateLimit().recoveryWindowMinutes() * 60L
        );

        UserEntity user = userRepository.findByEmailIgnoreCase(normalizedEmail).orElse(null);
        if (user != null && user.getAccountStatus() == AccountStatus.ACTIVE) {
            String rawToken = passwordResetPort.createResetToken(
                    PrincipalType.INTERNAL_USER.name(), user.getId(), ipAddress
            );
            authNotificationPort.sendPasswordResetToken(
                    PrincipalType.INTERNAL_USER.name(), user.getId(), user.getEmail(), rawToken
            );
            auditEventPublisher.record(AuditEventRequest.success(
                    null,
                    user.getId(),
                    "INTERNAL_USER",
                    "AUTH_PASSWORD_RECOVERY_REQUESTED",
                    "User",
                    user.getId(),
                    null,
                    null,
                    ipAddress
            ));
        } else {
            auditEventPublisher.record(AuditEventRequest.success(
                    null,
                    null,
                    "ANONYMOUS",
                    "AUTH_PASSWORD_RECOVERY_IGNORED",
                    "User",
                    null,
                    null,
                    null,
                    ipAddress
            ));
        }
    }

    @Override
    @Transactional
    public void resetPassword(ResetPasswordCommand command, String ipAddress) {
        authRateLimitPort.checkAndIncrement(
                "INTERNAL_RESET_PWD_IP:" + ipAddress,
                securityProperties.rateLimit().authRequestsPerMinutePerIp(),
                60L
        );

        passwordSecurityPort.validatePasswordPolicy(command.newPassword());
        UUID userId = passwordResetPort.consumeResetToken(PrincipalType.INTERNAL_USER.name(), command.token());
        UserEntity user = userRepository.findById(userId)
                .orElseThrow(() -> new BadRequestException("INVALID_RESET_TOKEN", "Password reset token is invalid"));

        if (user.getAccountStatus() != AccountStatus.ACTIVE) {
            throw new ForbiddenException("ACCOUNT_DISABLED", "User account is not active");
        }

        String newHash = passwordSecurityPort.hashPassword(command.newPassword());
        user.updatePassword(newHash, Instant.now());
        userRepository.save(user);

        tokenSessionPort.revokeAllForPrincipal(PrincipalType.INTERNAL_USER.name(), user.getId(), "PASSWORD_RESET");
        tokenSessionPort.revokeAllForPrincipal(PrincipalType.SUPER_ADMIN.name(), user.getId(), "PASSWORD_RESET");

        auditEventPublisher.record(AuditEventRequest.success(
                null,
                user.getId(),
                "INTERNAL_USER",
                "AUTH_PASSWORD_RESET",
                "User",
                user.getId(),
                null,
                null,
                ipAddress
        ));
    }

    @Override
    @Transactional
    public void changePassword(AuthenticatedPrincipal principal, ChangePasswordCommand command, String ipAddress) {
        requireInternalOrPlatformPrincipal(principal);
        UserEntity user = userRepository.findById(principal.principalId())
                .orElseThrow(() -> new ResourceNotFoundException("User", principal.principalId()));

        if (!passwordSecurityPort.matches(command.currentPassword(), user.getPasswordHash())) {
            auditEventPublisher.recordImmediate(AuditEventRequest.failure(
                    principal.activeCompanyId(),
                    principal.principalId(),
                    principal.actorType(),
                    "AUTH_PASSWORD_CHANGE_FAILED",
                    "User",
                    principal.principalId(),
                    ipAddress,
                    "Current password verification failed"
            ));
            throw new UnauthorizedException("INVALID_CURRENT_PASSWORD", "Current password is incorrect");
        }

        if (passwordSecurityPort.matches(command.newPassword(), user.getPasswordHash())) {
            throw new BadRequestException("PASSWORD_REUSE_NOT_ALLOWED", "New password must differ from current password");
        }

        String newHash = passwordSecurityPort.hashPassword(command.newPassword());
        user.updatePassword(newHash, Instant.now());
        userRepository.save(user);

        tokenSessionPort.revokeAllForPrincipal(PrincipalType.INTERNAL_USER.name(), user.getId(), "PASSWORD_CHANGED");
        tokenSessionPort.revokeAllForPrincipal(PrincipalType.SUPER_ADMIN.name(), user.getId(), "PASSWORD_CHANGED");

        auditEventPublisher.record(AuditEventRequest.success(
                principal.activeCompanyId(),
                user.getId(),
                principal.actorType(),
                "AUTH_PASSWORD_CHANGED",
                "User",
                user.getId(),
                null,
                null,
                ipAddress
        ));
    }

    @Override
    @Transactional
    public UserProfileView activateAccount(ActivateAccountCommand command, String ipAddress) {
        UUID userId = accountActivationPort.consumeActivationToken(PrincipalType.INTERNAL_USER.name(), command.token());
        UserEntity user = userRepository.findById(userId)
                .orElseThrow(() -> new BadRequestException("INVALID_ACTIVATION_TOKEN", "Activation token is invalid"));

        if (user.getAccountStatus() == AccountStatus.DISABLED || user.getAccountStatus() == AccountStatus.SUSPENDED) {
            throw new ForbiddenException("ACCOUNT_DISABLED", "Account cannot be activated in its current status");
        }

        String passwordHash = null;
        if (command.password() != null && !command.password().isBlank()) {
            passwordHash = passwordSecurityPort.hashPassword(command.password());
        } else if (user.getPasswordHash() == null) {
            throw new BadRequestException("PASSWORD_REQUIRED", "A password must be set to activate this account");
        }

        user.activateWithPassword(passwordHash, command.fullName(), Instant.now());
        UserEntity saved = userRepository.save(user);

        auditEventPublisher.record(AuditEventRequest.success(
                null,
                saved.getId(),
                "INTERNAL_USER",
                "ACCOUNT_ACTIVATED",
                "User",
                saved.getId(),
                null,
                Map.of("email", saved.getEmail(), "status", saved.getAccountStatus().name()),
                ipAddress
        ));
        return toUserProfileView(saved, PrincipalType.INTERNAL_USER.name());
    }

    @Override
    @Transactional(readOnly = true)
    public CurrentUserView getCurrentUser(AuthenticatedPrincipal principal) {
        requireInternalOrPlatformPrincipal(principal);
        UserEntity user = userRepository.findById(principal.principalId())
                .orElseThrow(() -> new ResourceNotFoundException("User", principal.principalId()));
        List<MembershipSummaryView> memberships = membershipService.listActiveUserMemberships(user.getId());
        ActiveCompanyContextView activeCompany = buildCompanyContext(user.getId(), principal.activeCompanyId());
        return new CurrentUserView(toUserProfileView(user, principal.actorType()), activeCompany, memberships);
    }

    @Override
    @Transactional(readOnly = true)
    public List<MembershipSummaryView> listMyMemberships(AuthenticatedPrincipal principal) {
        requireInternalOrPlatformPrincipal(principal);
        return membershipService.listActiveUserMemberships(principal.principalId());
    }

    @Override
    @Transactional
    public AuthResult switchActiveCompany(
            AuthenticatedPrincipal principal,
            SwitchCompanyCommand command,
            String ipAddress
    ) {
        requireInternalOrPlatformPrincipal(principal);
        UserEntity user = userRepository.findById(principal.principalId())
                .orElseThrow(() -> new ResourceNotFoundException("User", principal.principalId()));

        if (user.getAccountStatus() != AccountStatus.ACTIVE) {
            throw new ForbiddenException("ACCOUNT_DISABLED", "User account is not active");
        }

        Optional<ResolvedMembershipAuthorization> membershipOpt =
                membershipService.findActiveMembership(user.getId(), command.companyId());
        if (membershipOpt.isEmpty()) {
            auditEventPublisher.recordImmediate(AuditEventRequest.denied(
                    command.companyId(),
                    user.getId(),
                    principal.actorType(),
                    "COMPANY_SWITCH_DENIED",
                    "Company",
                    command.companyId(),
                    ipAddress,
                    "Attempted to switch into company without an active membership"
            ));
            throw new ForbiddenException(
                    "COMPANY_ACCESS_DENIED",
                    "You do not have an active membership in the requested company"
            );
        }

        tokenSessionPort.updateSessionActiveCompany(principal.sessionId(), user.getId(), command.companyId());
        String newAccessToken = tokenSessionPort.issueAccessToken(
                principal.actorType(),
                user.getId(),
                user.getEmail(),
                user.getFullName(),
                principal.sessionId(),
                command.companyId()
        );

        ActiveCompanyContextView activeCompany = buildCompanyContext(user.getId(), command.companyId());
        List<MembershipSummaryView> activeMemberships = membershipService.listActiveUserMemberships(user.getId());

        auditEventPublisher.record(AuditEventRequest.success(
                command.companyId(),
                user.getId(),
                principal.actorType(),
                "COMPANY_CONTEXT_SWITCHED",
                "Company",
                command.companyId(),
                Map.of("previousCompanyId", String.valueOf(principal.activeCompanyId())),
                Map.of("activeCompanyId", command.companyId().toString()),
                ipAddress
        ));

        AuthTokenResponse body = new AuthTokenResponse(
                "Bearer",
                newAccessToken,
                securityProperties.jwt().accessTokenTtlSeconds(),
                toUserProfileView(user, principal.actorType()),
                activeCompany,
                activeMemberships,
                false
        );
        return new AuthResult(body, null, 0L);
    }

    @Override
    @Transactional(readOnly = true)
    public ActiveCompanyContextView getCurrentCompanyContext(AuthenticatedPrincipal principal) {
        requireInternalOrPlatformPrincipal(principal);
        if (principal.activeCompanyId() == null) {
            throw new ForbiddenException("COMPANY_CONTEXT_REQUIRED", "No active company context is selected");
        }
        ActiveCompanyContextView view = buildCompanyContext(principal.principalId(), principal.activeCompanyId());
        if (view == null) {
            throw new ForbiddenException("COMPANY_ACCESS_DENIED", "Active company membership could not be verified");
        }
        return view;
    }

    @Override
    public Set<String> getMyPermissions(AuthenticatedPrincipal principal) {
        requireInternalOrPlatformPrincipal(principal);
        return principal.permissions();
    }

    @Override
    @Transactional(readOnly = true)
    public List<TokenSessionPort.SessionView> listMySessions(AuthenticatedPrincipal principal) {
        requireInternalOrPlatformPrincipal(principal);
        return tokenSessionPort.listActiveSessions(principal.actorType(), principal.principalId(), principal.sessionId());
    }

    @Override
    @Transactional
    public void revokeMySession(AuthenticatedPrincipal principal, UUID sessionId, String ipAddress) {
        requireInternalOrPlatformPrincipal(principal);
        tokenSessionPort.revokeSessionById(
                principal.actorType(),
                principal.principalId(),
                sessionId,
                "USER_REVOKED_SESSION",
                ipAddress
        );
    }

    private UUID resolveLoginCompanyId(
            UUID userId,
            PrincipalType principalType,
            UUID requestedCompanyId,
            List<MembershipSummaryView> activeMemberships,
            String ipAddress
    ) {
        if (requestedCompanyId != null) {
            if (!membershipService.hasActiveMembershipInCompany(userId, requestedCompanyId)) {
                auditEventPublisher.recordImmediate(AuditEventRequest.denied(
                        requestedCompanyId,
                        userId,
                        principalType.name(),
                        "COMPANY_ACCESS_DENIED",
                        "Company",
                        requestedCompanyId,
                        ipAddress,
                        "Login requested companyId without active membership"
                ));
                throw new ForbiddenException(
                        "COMPANY_ACCESS_DENIED",
                        "You do not have an active membership in the requested company"
                );
            }
            return requestedCompanyId;
        }
        if (principalType == PrincipalType.INTERNAL_USER && activeMemberships.size() == 1) {
            return activeMemberships.getFirst().companyId();
        }
        return null;
    }

    private ActiveCompanyContextView buildCompanyContext(UUID userId, UUID companyId) {
        if (companyId == null) {
            return null;
        }
        return membershipService.findActiveMembership(userId, companyId)
                .map(auth -> {
                    LocationScopeSnapshot scope = locationScopePort.resolveScope(
                            companyId, auth.membershipId(), auth.roleCodes()
                    );
                    return new ActiveCompanyContextView(
                            auth.companyId(),
                            auth.companyCode(),
                            auth.companyName(),
                            auth.membershipId(),
                            auth.roleCodes(),
                            auth.permissionCodes(),
                            scope.companyWideAccess(),
                            scope.allowedBranchIds(),
                            scope.allowedWarehouseIds()
                    );
                })
                .orElse(null);
    }

    private void requireInternalOrPlatformPrincipal(AuthenticatedPrincipal principal) {
        if (principal == null || !INTERNAL_AND_PLATFORM_TYPES.contains(principal.actorType())) {
            throw new ForbiddenException("FORBIDDEN", "Customer portal accounts cannot access internal user operations");
        }
    }

    private UserProfileView toUserProfileView(UserEntity user, String actorType) {
        boolean isOwner = PrincipalType.INTERNAL_USER.name().equals(actorType) && user.isCompanyOwner();
        return new UserProfileView(
                user.getId(),
                user.getFullName(),
                user.getEmail(),
                user.getPhoneNumber(),
                actorType,
                user.getAccountStatus().name(),
                user.isEmailVerified(),
                isOwner
        );
    }

    private String normalizeEmail(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
