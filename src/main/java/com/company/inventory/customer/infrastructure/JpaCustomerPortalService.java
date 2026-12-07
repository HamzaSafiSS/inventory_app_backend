package com.company.inventory.customer.infrastructure;

import com.company.inventory.audit.application.AuditEventPublisher;
import com.company.inventory.audit.application.AuditEventRequest;
import com.company.inventory.common.api.PagedResponse;
import com.company.inventory.common.application.security.AuthenticatedPrincipal;
import com.company.inventory.common.config.SecurityProperties;
import com.company.inventory.common.exception.BadRequestException;
import com.company.inventory.common.exception.ConflictException;
import com.company.inventory.common.exception.ForbiddenException;
import com.company.inventory.common.exception.RateLimitExceededException;
import com.company.inventory.common.exception.ResourceNotFoundException;
import com.company.inventory.common.exception.UnauthorizedException;
import com.company.inventory.customer.application.CustomerAdminService;
import com.company.inventory.customer.application.CustomerPortalService;
import com.company.inventory.customer.domain.CustomerAccountEntity;
import com.company.inventory.customer.domain.CustomerAccountLinkEntity;
import com.company.inventory.customer.domain.CustomerAccountStatus;
import com.company.inventory.customer.domain.CustomerEntity;
import com.company.inventory.customer.domain.CustomerLinkStatus;
import com.company.inventory.customer.domain.CustomerStatus;
import com.company.inventory.customer.domain.CustomerType;
import com.company.inventory.identity.application.AuthNotificationPort;
import com.company.inventory.identity.application.AuthRateLimitPort;
import com.company.inventory.identity.application.CustomerPrincipalLookup;
import com.company.inventory.identity.application.PasswordResetPort;
import com.company.inventory.identity.application.PasswordSecurityPort;
import com.company.inventory.identity.application.TokenSessionPort;
import com.company.inventory.tenant.application.CompanyManagementPort;
import com.company.inventory.tenant.application.CompanyView;
import com.company.inventory.tenant.application.TenantContextPort;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
class JpaCustomerPortalService implements CustomerPortalService, CustomerAdminService, CustomerPrincipalLookup {

    private static final String CUSTOMER_PORTAL_TYPE = "CUSTOMER_PORTAL";
    private static final Set<String> CUSTOMER_PORTAL_TYPES = Set.of(CUSTOMER_PORTAL_TYPE);

    private final CustomerRepository customerRepository;
    private final CustomerAccountRepository customerAccountRepository;
    private final CustomerAccountLinkRepository customerAccountLinkRepository;
    private final CompanyManagementPort companyManagementPort;
    private final PasswordSecurityPort passwordSecurityPort;
    private final TokenSessionPort tokenSessionPort;
    private final AuthRateLimitPort authRateLimitPort;
    private final PasswordResetPort passwordResetPort;
    private final AuthNotificationPort authNotificationPort;
    private final CustomerSecurityMutationHelper mutationHelper;
    private final TenantContextPort tenantContextPort;
    private final AuditEventPublisher auditEventPublisher;
    private final SecurityProperties securityProperties;

    JpaCustomerPortalService(
            CustomerRepository customerRepository,
            CustomerAccountRepository customerAccountRepository,
            CustomerAccountLinkRepository customerAccountLinkRepository,
            CompanyManagementPort companyManagementPort,
            PasswordSecurityPort passwordSecurityPort,
            TokenSessionPort tokenSessionPort,
            AuthRateLimitPort authRateLimitPort,
            PasswordResetPort passwordResetPort,
            AuthNotificationPort authNotificationPort,
            CustomerSecurityMutationHelper mutationHelper,
            TenantContextPort tenantContextPort,
            AuditEventPublisher auditEventPublisher,
            SecurityProperties securityProperties
    ) {
        this.customerRepository = customerRepository;
        this.customerAccountRepository = customerAccountRepository;
        this.customerAccountLinkRepository = customerAccountLinkRepository;
        this.companyManagementPort = companyManagementPort;
        this.passwordSecurityPort = passwordSecurityPort;
        this.tokenSessionPort = tokenSessionPort;
        this.authRateLimitPort = authRateLimitPort;
        this.passwordResetPort = passwordResetPort;
        this.authNotificationPort = authNotificationPort;
        this.mutationHelper = mutationHelper;
        this.tenantContextPort = tenantContextPort;
        this.auditEventPublisher = auditEventPublisher;
        this.securityProperties = securityProperties;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<CustomerPrincipalStatus> findActiveCustomerAccount(UUID customerAccountId) {
        return customerAccountRepository.findById(customerAccountId)
                .map(acc -> new CustomerPrincipalStatus(
                        acc.getId(),
                        acc.getEmail(),
                        acc.getFullName(),
                        acc.getAccountStatus() == CustomerAccountStatus.ACTIVE
                ));
    }

    @Override
    @Transactional
    public CustomerAccountView register(RegisterCustomerAccountCommand command, String ipAddress) {
        authRateLimitPort.checkAndIncrement(
                "PORTAL_REG_IP:" + ipAddress,
                securityProperties.rateLimit().authRequestsPerMinutePerIp(),
                60L
        );

        String email = command.email().trim().toLowerCase(Locale.ROOT);
        if (customerAccountRepository.existsByEmailIgnoreCase(email)) {
            throw new ConflictException("EMAIL_ALREADY_REGISTERED", "A customer portal account with this email already exists");
        }

        String passwordHash = passwordSecurityPort.hashPassword(command.password());
        CustomerAccountEntity saved = customerAccountRepository.save(new CustomerAccountEntity(
                command.fullName().trim(),
                email,
                trimToNull(command.phoneNumber()),
                passwordHash,
                CustomerAccountStatus.ACTIVE,
                true
        ));

        auditEventPublisher.record(AuditEventRequest.success(
                null,
                saved.getId(),
                CUSTOMER_PORTAL_TYPE,
                "CUSTOMER_PORTAL_REGISTERED",
                "CustomerAccount",
                saved.getId(),
                null,
                Map.of("email", saved.getEmail()),
                ipAddress
        ));

        return toAccountView(saved);
    }

    @Override
    @Transactional
    public CustomerAuthResult login(LoginCustomerAccountCommand command, String ipAddress, String userAgent) {
        authRateLimitPort.checkAndIncrement(
                "PORTAL_LOGIN_IP:" + ipAddress,
                securityProperties.rateLimit().authRequestsPerMinutePerIp(),
                60L
        );

        String email = command.email().trim().toLowerCase(Locale.ROOT);
        Instant now = Instant.now();

        CustomerAccountEntity account = customerAccountRepository.findByEmailIgnoreCase(email).orElse(null);
        if (account == null) {
            passwordSecurityPort.verifyDummyPassword(command.password());
            auditEventPublisher.recordImmediate(AuditEventRequest.failure(
                    null,
                    null,
                    "ANONYMOUS",
                    "CUSTOMER_PORTAL_LOGIN_FAILED",
                    "CustomerAccount",
                    null,
                    ipAddress,
                    "Invalid customer portal credentials"
            ));
            throw new UnauthorizedException("INVALID_CREDENTIALS", "Invalid email or password");
        }

        if (account.isCurrentlyLocked(now)) {
            throw new RateLimitExceededException("Customer account is temporarily locked due to repeated failed attempts");
        }

        if (!passwordSecurityPort.matches(command.password(), account.getPasswordHash())) {
            boolean lockedNow = mutationHelper.recordFailedCustomerLoginAttempt(
                    account.getId(),
                    securityProperties.lockout().maxFailedAttempts(),
                    securityProperties.lockout().lockoutDurationMinutes(),
                    ipAddress
            );
            auditEventPublisher.recordImmediate(AuditEventRequest.failure(
                    null,
                    account.getId(),
                    CUSTOMER_PORTAL_TYPE,
                    "CUSTOMER_PORTAL_LOGIN_FAILED",
                    "CustomerAccount",
                    account.getId(),
                    ipAddress,
                    "Invalid password"
            ));
            if (lockedNow) {
                throw new RateLimitExceededException("Customer account is temporarily locked due to repeated failed attempts");
            }
            throw new UnauthorizedException("INVALID_CREDENTIALS", "Invalid email or password");
        }

        if (account.getAccountStatus() != CustomerAccountStatus.ACTIVE) {
            throw new ForbiddenException("ACCOUNT_DISABLED", "Customer portal account is not active");
        }

        account.resetFailedLogins(now);
        customerAccountRepository.save(account);

        TokenSessionPort.IssuedSessionTokens tokens = tokenSessionPort.issueNewSession(
                CUSTOMER_PORTAL_TYPE,
                account.getId(),
                account.getEmail(),
                account.getFullName(),
                null,
                ipAddress,
                userAgent
        );

        auditEventPublisher.record(AuditEventRequest.success(
                null,
                account.getId(),
                CUSTOMER_PORTAL_TYPE,
                "CUSTOMER_PORTAL_LOGIN_SUCCESS",
                "RefreshSession",
                tokens.sessionId(),
                null,
                null,
                ipAddress
        ));

        CustomerAuthTokenResponse body = new CustomerAuthTokenResponse(
                "Bearer",
                tokens.accessToken(),
                tokens.accessTokenExpiresInSeconds(),
                toAccountView(account)
        );
        return new CustomerAuthResult(body, tokens.rawRefreshToken(), tokens.refreshTokenExpiresInSeconds());
    }

    @Override
    @Transactional
    public CustomerAuthResult refresh(String rawRefreshToken, String ipAddress, String userAgent) {
        authRateLimitPort.checkAndIncrement(
                "PORTAL_REFRESH_IP:" + ipAddress,
                securityProperties.rateLimit().authRequestsPerMinutePerIp(),
                60L
        );

        TokenSessionPort.RotatedSessionTokens rotated = tokenSessionPort.rotateRefreshSession(
                CUSTOMER_PORTAL_TYPES,
                rawRefreshToken,
                ipAddress,
                userAgent,
                (accountId, _) -> {
                    CustomerAccountEntity account = customerAccountRepository.findById(accountId)
                            .orElseThrow(() -> new UnauthorizedException("INVALID_TOKEN", "Customer account not found"));
                    if (account.getAccountStatus() != CustomerAccountStatus.ACTIVE) {
                        throw new ForbiddenException("ACCOUNT_DISABLED", "Customer portal account is not active");
                    }
                }
        );

        CustomerAccountEntity account = customerAccountRepository.findById(rotated.principalId())
                .orElseThrow(() -> new UnauthorizedException("INVALID_TOKEN", "Customer account not found"));

        String accessToken = tokenSessionPort.issueAccessToken(
                CUSTOMER_PORTAL_TYPE,
                account.getId(),
                account.getEmail(),
                account.getFullName(),
                rotated.newSessionId(),
                null
        );

        CustomerAuthTokenResponse body = new CustomerAuthTokenResponse(
                "Bearer",
                accessToken,
                rotated.accessTokenExpiresInSeconds(),
                toAccountView(account)
        );
        return new CustomerAuthResult(body, rotated.rawRefreshToken(), rotated.refreshTokenExpiresInSeconds());
    }

    @Override
    @Transactional
    public void logout(String rawRefreshToken, AuthenticatedPrincipal principal, String ipAddress) {
        tokenSessionPort.revokeByRawRefreshToken(CUSTOMER_PORTAL_TYPES, rawRefreshToken, "CUSTOMER_LOGOUT");
        if (principal != null && CUSTOMER_PORTAL_TYPE.equals(principal.actorType()) && principal.sessionId() != null) {
            tokenSessionPort.revokeSessionById(
                    CUSTOMER_PORTAL_TYPE,
                    principal.principalId(),
                    principal.sessionId(),
                    "CUSTOMER_LOGOUT",
                    ipAddress
            );
        }
        auditEventPublisher.record(AuditEventRequest.success(
                null,
                principal != null ? principal.principalId() : null,
                CUSTOMER_PORTAL_TYPE,
                "CUSTOMER_PORTAL_LOGOUT",
                "CustomerAccount",
                principal != null ? principal.principalId() : null,
                null,
                null,
                ipAddress
        ));
    }

    @Override
    @Transactional
    public void forgotPassword(ForgotPasswordCommand command, String ipAddress) {
        authRateLimitPort.checkAndIncrement(
                "PORTAL_FORGOT_PWD_IP:" + ipAddress,
                securityProperties.rateLimit().recoveryRequestsPerWindow(),
                securityProperties.rateLimit().recoveryWindowMinutes() * 60L
        );

        String email = command.email().trim().toLowerCase(Locale.ROOT);
        CustomerAccountEntity account = customerAccountRepository.findByEmailIgnoreCase(email).orElse(null);
        if (account != null && account.getAccountStatus() == CustomerAccountStatus.ACTIVE) {
            String rawToken = passwordResetPort.createResetToken(CUSTOMER_PORTAL_TYPE, account.getId(), ipAddress);
            authNotificationPort.sendPasswordResetToken(
                    CUSTOMER_PORTAL_TYPE, account.getId(), account.getEmail(), rawToken
            );
        }
    }

    @Override
    @Transactional
    public void resetPassword(ResetPasswordCommand command, String ipAddress) {
        passwordSecurityPort.validatePasswordPolicy(command.newPassword());
        UUID accountId = passwordResetPort.consumeResetToken(CUSTOMER_PORTAL_TYPE, command.token());
        CustomerAccountEntity account = customerAccountRepository.findById(accountId)
                .orElseThrow(() -> new BadRequestException("INVALID_RESET_TOKEN", "Password reset token is invalid"));

        if (account.getAccountStatus() != CustomerAccountStatus.ACTIVE) {
            throw new ForbiddenException("ACCOUNT_DISABLED", "Customer portal account is not active");
        }
        String newHash = passwordSecurityPort.hashPassword(command.newPassword());
        account.updatePassword(newHash, Instant.now());
        customerAccountRepository.save(account);
        tokenSessionPort.revokeAllForPrincipal(CUSTOMER_PORTAL_TYPE, account.getId(), "PASSWORD_RESET");

        auditEventPublisher.record(AuditEventRequest.success(
                null,
                account.getId(),
                CUSTOMER_PORTAL_TYPE,
                "CUSTOMER_PORTAL_PASSWORD_RESET",
                "CustomerAccount",
                account.getId(),
                null,
                null,
                ipAddress
        ));
    }

    @Override
    @Transactional(readOnly = true)
    public CustomerPortalProfileView getPortalProfile(AuthenticatedPrincipal principal) {
        requireCustomerPortalPrincipal(principal);
        CustomerAccountEntity account = customerAccountRepository.findById(principal.principalId())
                .orElseThrow(() -> new ResourceNotFoundException("CustomerAccount", principal.principalId()));
        List<LinkedCompanyView> linked = listLinkedCompanies(principal);
        return new CustomerPortalProfileView(toAccountView(account), linked);
    }

    @Override
    @Transactional(readOnly = true)
    public List<LinkedCompanyView> listLinkedCompanies(AuthenticatedPrincipal principal) {
        requireCustomerPortalPrincipal(principal);
        UUID accountId = principal.principalId();
        tenantContextPort.applyTransactionCustomerAccountContext(accountId);
        tenantContextPort.applyTransactionRlsScope(CUSTOMER_PORTAL_TYPE);

        List<CustomerAccountLinkEntity> links = customerAccountLinkRepository
                .findAllByCustomerAccountIdAndLinkStatusOrderByLinkedAtAsc(accountId, CustomerLinkStatus.ACTIVE);
        if (links.isEmpty()) {
            return List.of();
        }

        Map<UUID, CustomerEntity> customersById = customerRepository
                .findAllById(links.stream().map(CustomerAccountLinkEntity::getCustomerId).collect(Collectors.toSet()))
                .stream()
                .collect(Collectors.toMap(CustomerEntity::getId, c -> c));

        return links.stream()
                .map(link -> {
                    CompanyView company = companyManagementPort.findCompany(link.getCompanyId()).orElse(null);
                    CustomerEntity customer = customersById.get(link.getCustomerId());
                    if (company == null || customer == null) {
                        return null;
                    }
                    return new LinkedCompanyView(
                            company.id(),
                            company.companyCode(),
                            company.companyName(),
                            customer.getId(),
                            customer.getCustomerName(),
                            link.getLinkStatus().name(),
                            link.getLinkedAt()
                    );
                })
                .filter(v -> v != null)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public LinkedCustomerView getLinkedCustomer(AuthenticatedPrincipal principal, UUID customerId, String ipAddress) {
        requireCustomerPortalPrincipal(principal);
        UUID accountId = principal.principalId();
        tenantContextPort.applyTransactionCustomerAccountContext(accountId);
        tenantContextPort.applyTransactionRlsScope(CUSTOMER_PORTAL_TYPE);

        CustomerAccountLinkEntity link = customerAccountLinkRepository
                .findByCustomerAccountIdAndCustomerIdAndLinkStatus(accountId, customerId, CustomerLinkStatus.ACTIVE)
                .orElse(null);
        if (link == null) {
            auditEventPublisher.recordImmediate(AuditEventRequest.denied(
                    null,
                    accountId,
                    CUSTOMER_PORTAL_TYPE,
                    "CUSTOMER_PORTAL_IDOR_DENIED",
                    "Customer",
                    customerId,
                    ipAddress,
                    "Customer portal account attempted to access unlinked customer record"
            ));
            throw new ForbiddenException("CUSTOMER_ACCESS_DENIED", "You do not have access to this customer record");
        }

        CustomerEntity customer = customerRepository.findByIdAndCompanyId(customerId, link.getCompanyId())
                .orElseThrow(() -> new ResourceNotFoundException("Customer", customerId));

        return new LinkedCustomerView(
                customer.getId(),
                customer.getCompanyId(),
                customer.getCustomerType().name(),
                customer.getCustomerName(),
                customer.getEmail(),
                customer.getPhoneNumber(),
                customer.getStatus().name()
        );
    }

    @Override
    @Transactional(readOnly = true)
    public PagedResponse<CustomerView> listCompanyCustomers(AuthenticatedPrincipal principal, Pageable pageable) {
        UUID companyId = requireCompanyId(principal);
        tenantContextPort.applyTransactionTenantContext(companyId);
        Page<CustomerView> page = customerRepository.findAllByCompanyId(companyId, pageable).map(this::toCustomerView);
        return PagedResponse.from(page);
    }

    @Override
    @Transactional
    public CustomerView createCompanyCustomer(
            AuthenticatedPrincipal principal,
            CreateCustomerCommand command,
            String ipAddress
    ) {
        UUID companyId = requireCompanyId(principal);
        tenantContextPort.applyTransactionTenantContext(companyId);

        CustomerType type = CustomerType.INDIVIDUAL;
        if (command.customerType() != null && !command.customerType().isBlank()) {
            try {
                type = CustomerType.valueOf(command.customerType().trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException ex) {
                throw new BadRequestException("INVALID_CUSTOMER_TYPE", "Invalid customerType: " + command.customerType());
            }
        }

        CustomerEntity saved = customerRepository.save(new CustomerEntity(
                companyId,
                type,
                command.customerName().trim(),
                trimToNull(command.email()),
                trimToNull(command.phoneNumber()),
                trimToNull(command.taxIdentificationNumber())
        ));

        auditEventPublisher.record(AuditEventRequest.success(
                companyId,
                principal.principalId(),
                principal.actorType(),
                "CUSTOMER_CREATED",
                "Customer",
                saved.getId(),
                null,
                Map.of("customerName", saved.getCustomerName()),
                ipAddress
        ));
        return toCustomerView(saved);
    }

    @Override
    @Transactional(readOnly = true)
    public CustomerView getCompanyCustomer(AuthenticatedPrincipal principal, UUID customerId) {
        UUID companyId = requireCompanyId(principal);
        tenantContextPort.applyTransactionTenantContext(companyId);
        CustomerEntity customer = customerRepository.findByIdAndCompanyId(customerId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Customer", customerId));
        return toCustomerView(customer);
    }

    @Override
    @Transactional
    public CustomerPortalLinkView linkPortalAccountToCustomer(
            AuthenticatedPrincipal principal,
            UUID customerId,
            LinkPortalAccountCommand command,
            String ipAddress
    ) {
        UUID companyId = requireCompanyId(principal);
        tenantContextPort.applyTransactionTenantContext(companyId);

        CustomerEntity customer = customerRepository.findByIdAndCompanyId(customerId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Customer", customerId));

        CustomerAccountEntity account;
        if (command.customerAccountId() != null) {
            account = customerAccountRepository.findById(command.customerAccountId())
                    .orElseThrow(() -> new ResourceNotFoundException("CustomerAccount", command.customerAccountId()));
        } else if (command.customerAccountEmail() != null && !command.customerAccountEmail().isBlank()) {
            account = customerAccountRepository
                    .findByEmailIgnoreCase(command.customerAccountEmail().trim().toLowerCase(Locale.ROOT))
                    .orElseThrow(() -> new ResourceNotFoundException(
                            "CustomerAccount", command.customerAccountEmail()
                    ));
        } else {
            throw new BadRequestException(
                    "MISSING_CUSTOMER_ACCOUNT_IDENTIFIER",
                    "Either customerAccountId or customerAccountEmail is required"
            );
        }

        if (customerAccountLinkRepository.existsByCustomerAccountIdAndCustomerId(account.getId(), customer.getId())) {
            throw new ConflictException("CUSTOMER_ACCOUNT_ALREADY_LINKED", "Portal account is already linked to this customer");
        }

        CustomerAccountLinkEntity saved = customerAccountLinkRepository.save(
                new CustomerAccountLinkEntity(companyId, account.getId(), customer.getId(), Instant.now())
        );

        auditEventPublisher.record(AuditEventRequest.success(
                companyId,
                principal.principalId(),
                principal.actorType(),
                "CUSTOMER_PORTAL_LINKED",
                "CustomerAccountLink",
                saved.getId(),
                null,
                Map.of("customerId", customer.getId(), "customerAccountId", account.getId()),
                ipAddress
        ));

        return new CustomerPortalLinkView(
                saved.getId(),
                saved.getCompanyId(),
                saved.getCustomerId(),
                saved.getCustomerAccountId(),
                saved.getLinkStatus().name(),
                saved.getLinkedAt()
        );
    }

    private void requireCustomerPortalPrincipal(AuthenticatedPrincipal principal) {
        if (principal == null || !CUSTOMER_PORTAL_TYPE.equals(principal.actorType())) {
            throw new ForbiddenException("FORBIDDEN", "Only customer portal accounts may access this endpoint");
        }
    }

    private UUID requireCompanyId(AuthenticatedPrincipal principal) {
        if (principal == null || principal.activeCompanyId() == null) {
            throw new ForbiddenException("COMPANY_CONTEXT_REQUIRED", "An active company context is required");
        }
        return principal.activeCompanyId();
    }

    private CustomerAccountView toAccountView(CustomerAccountEntity entity) {
        return new CustomerAccountView(
                entity.getId(),
                entity.getFullName(),
                entity.getEmail(),
                entity.getPhoneNumber(),
                entity.getAccountStatus().name(),
                entity.isEmailVerified()
        );
    }

    private CustomerView toCustomerView(CustomerEntity entity) {
        return new CustomerView(
                entity.getId(),
                entity.getCompanyId(),
                entity.getCustomerType().name(),
                entity.getCustomerName(),
                entity.getEmail(),
                entity.getPhoneNumber(),
                entity.getTaxIdentificationNumber(),
                entity.getStatus().name(),
                entity.getCreatedAt()
        );
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}

