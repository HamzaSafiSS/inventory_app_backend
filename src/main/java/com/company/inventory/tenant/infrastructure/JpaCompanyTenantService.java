package com.company.inventory.tenant.infrastructure;

import com.company.inventory.audit.application.AuditEventPublisher;
import com.company.inventory.audit.application.AuditEventRequest;
import com.company.inventory.common.application.security.AuthenticatedPrincipal;
import com.company.inventory.common.domain.MoneyConstants;
import com.company.inventory.common.exception.BadRequestException;
import com.company.inventory.common.exception.BusinessRuleException;
import com.company.inventory.common.exception.ForbiddenException;
import com.company.inventory.common.exception.ResourceNotFoundException;
import com.company.inventory.tenant.application.CompanyTenantService;
import com.company.inventory.tenant.application.CompanyView;
import com.company.inventory.tenant.application.TenantContextPort;
import com.company.inventory.tenant.domain.CompanyEntity;
import com.company.inventory.tenant.domain.CompanyInventoryPolicyEntity;
import com.company.inventory.tenant.domain.CompanySettingEntity;
import com.company.inventory.tenant.domain.CompanyStatus;
import com.company.inventory.tenant.domain.ReservationPolicyType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

@Service
class JpaCompanyTenantService implements CompanyTenantService {

    private static final int DEFAULT_ONLINE_RESERVATION_MINUTES = 30;
    private static final Pattern SENSITIVE_SETTING_PATTERN = Pattern.compile(
            "(?i)(password|passwd|secret|private[_\\-.]?key|api[_\\-.]?key|apikey|access[_\\-.]?token|refresh[_\\-.]?token|auth[_\\-.]?token|token|credential|encryption[_\\-.]?key|signing[_\\-.]?key)"
    );

    private final CompanyRepository companyRepository;
    private final CompanySettingRepository settingRepository;
    private final CompanyInventoryPolicyRepository policyRepository;
    private final TenantContextPort tenantContextPort;
    private final AuditEventPublisher auditEventPublisher;

    JpaCompanyTenantService(
            CompanyRepository companyRepository,
            CompanySettingRepository settingRepository,
            CompanyInventoryPolicyRepository policyRepository,
            TenantContextPort tenantContextPort,
            AuditEventPublisher auditEventPublisher
    ) {
        this.companyRepository = companyRepository;
        this.settingRepository = settingRepository;
        this.policyRepository = policyRepository;
        this.tenantContextPort = tenantContextPort;
        this.auditEventPublisher = auditEventPublisher;
    }

    @Override
    @Transactional(readOnly = true)
    public CompanyView getCurrentCompany(AuthenticatedPrincipal principal) {
        UUID companyId = requireActiveCompanyContext(principal);
        CompanyEntity company = companyRepository.findById(companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Company", companyId));
        return toCompanyView(company);
    }

    @Override
    @Transactional
    public CompanyView updateCurrentCompanyProfile(
            AuthenticatedPrincipal principal,
            UpdateCurrentCompanyProfileCommand command,
            String ipAddress
    ) {
        UUID companyId = requireActiveCompanyContext(principal);
        CompanyEntity company = requireActiveCompanyEntity(companyId);

        String requestedCurrency = trimToNull(command.defaultCurrency());
        if (requestedCurrency != null && !MoneyConstants.DEFAULT_CURRENCY_CODE.equalsIgnoreCase(requestedCurrency)) {
            throw new BusinessRuleException(
                    "UNSUPPORTED_CURRENCY",
                    "Only " + MoneyConstants.DEFAULT_CURRENCY_CODE + " is currently supported as company default currency"
            );
        }

        Map<String, Object> before = Map.of(
                "companyName", company.getCompanyName(),
                "defaultCurrency", company.getDefaultCurrency(),
                "defaultLanguage", company.getDefaultLanguage()
        );

        company.updateProfile(
                command.companyName(),
                command.legalName(),
                command.businessRegistrationNumber(),
                command.taxIdentificationNumber(),
                command.email(),
                command.phoneNumber(),
                command.address(),
                null
        );
        company.updateLocalization(requestedCurrency, trimToNull(command.defaultLanguage()));
        CompanyEntity saved = companyRepository.save(company);

        Map<String, Object> after = Map.of(
                "companyName", saved.getCompanyName(),
                "defaultCurrency", saved.getDefaultCurrency(),
                "defaultLanguage", saved.getDefaultLanguage()
        );
        auditEventPublisher.record(AuditEventRequest.success(
                companyId,
                principal.principalId(),
                principal.actorType(),
                "COMPANY_PROFILE_UPDATED",
                "Company",
                saved.getId(),
                before,
                after,
                ipAddress
        ));
        return toCompanyView(saved);
    }

    @Override
    @Transactional(readOnly = true)
    public List<CompanySettingView> listSettings(AuthenticatedPrincipal principal, String categoryFilter) {
        UUID companyId = requireActiveCompanyContext(principal);
        List<CompanySettingEntity> settings = (categoryFilter != null && !categoryFilter.isBlank())
                ? settingRepository.findAllByCompanyIdAndSettingCategoryOrderBySettingKeyAsc(
                        companyId,
                        normalizeCode(categoryFilter)
                )
                : settingRepository.findAllByCompanyIdOrderBySettingCategoryAscSettingKeyAsc(companyId);
        return settings.stream().map(this::toSettingView).toList();
    }

    @Override
    @Transactional
    public CompanySettingView upsertSetting(
            AuthenticatedPrincipal principal,
            UpsertCompanySettingCommand command,
            String ipAddress
    ) {
        UUID companyId = requireActiveCompanyContext(principal);
        requireActiveCompanyEntity(companyId);

        String category = normalizeCode(command.settingCategory());
        String key = normalizeCode(command.settingKey());
        if (SENSITIVE_SETTING_PATTERN.matcher(category).find() || SENSITIVE_SETTING_PATTERN.matcher(key).find()) {
            throw new BusinessRuleException(
                    "SENSITIVE_SETTING_NOT_ALLOWED",
                    "Sensitive configuration keys are not allowed in company operational settings"
            );
        }

        String value = command.settingValue().trim();
        String description = trimToNull(command.description());
        CompanySettingEntity existing = settingRepository
                .findByCompanyIdAndSettingCategoryAndSettingKey(companyId, category, key)
                .orElse(null);

        Map<String, Object> before = existing == null
                ? null
                : Map.of("category", existing.getSettingCategory(), "key", existing.getSettingKey(), "value", existing.getSettingValue());

        CompanySettingEntity saved;
        if (existing != null) {
            existing.updateSetting(value, description, principal.principalId());
            saved = settingRepository.save(existing);
        } else {
            saved = settingRepository.save(new CompanySettingEntity(
                    companyId,
                    category,
                    key,
                    value,
                    description,
                    principal.principalId()
            ));
        }

        Map<String, Object> after = Map.of(
                "category", saved.getSettingCategory(),
                "key", saved.getSettingKey(),
                "value", saved.getSettingValue()
        );
        auditEventPublisher.record(AuditEventRequest.success(
                companyId,
                principal.principalId(),
                principal.actorType(),
                "COMPANY_SETTING_UPSERTED",
                "CompanySetting",
                saved.getId(),
                before,
                after,
                ipAddress
        ));
        return toSettingView(saved);
    }

    @Override
    @Transactional
    public void deleteSetting(
            AuthenticatedPrincipal principal,
            String category,
            String key,
            String ipAddress
    ) {
        UUID companyId = requireActiveCompanyContext(principal);
        requireActiveCompanyEntity(companyId);
        String normalizedCategory = normalizeCode(category);
        String normalizedKey = normalizeCode(key);

        CompanySettingEntity existing = settingRepository
                .findByCompanyIdAndSettingCategoryAndSettingKey(companyId, normalizedCategory, normalizedKey)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Company setting not found: " + normalizedCategory + "." + normalizedKey
                ));

        Map<String, Object> before = Map.of(
                "category", existing.getSettingCategory(),
                "key", existing.getSettingKey(),
                "value", existing.getSettingValue()
        );
        settingRepository.delete(existing);

        auditEventPublisher.record(AuditEventRequest.success(
                companyId,
                principal.principalId(),
                principal.actorType(),
                "COMPANY_SETTING_DELETED",
                "CompanySetting",
                existing.getId(),
                before,
                null,
                ipAddress
        ));
    }

    @Override
    @Transactional(readOnly = true)
    public CompanyInventoryPolicyView getInventoryPolicy(AuthenticatedPrincipal principal) {
        UUID companyId = requireActiveCompanyContext(principal);
        return policyRepository.findByCompanyId(companyId)
                .map(this::toPolicyView)
                .orElseGet(() -> new CompanyInventoryPolicyView(
                        null,
                        companyId,
                        DEFAULT_ONLINE_RESERVATION_MINUTES,
                        "Online reservations expire after the configured duration unless confirmed/fulfilled.",
                        ReservationPolicyType.FULL_QUANTITY_REQUIRED.name(),
                        false,
                        null
                ));
    }

    @Override
    @Transactional
    public CompanyInventoryPolicyView updateInventoryPolicy(
            AuthenticatedPrincipal principal,
            UpdateInventoryPolicyCommand command,
            String ipAddress
    ) {
        UUID companyId = requireActiveCompanyContext(principal);
        requireActiveCompanyEntity(companyId);

        ReservationPolicyType policyType;
        try {
            policyType = ReservationPolicyType.valueOf(
                    command.defaultReservationPolicy().trim().toUpperCase(Locale.ROOT)
            );
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException(
                    "INVALID_RESERVATION_POLICY",
                    "Invalid reservation policy: " + command.defaultReservationPolicy()
            );
        }

        CompanyInventoryPolicyEntity existing = policyRepository.findByCompanyId(companyId).orElse(null);
        Map<String, Object> before = existing == null ? null : snapshotPolicy(existing);

        String expiryConditions = trimToNull(command.reservationExpiryConditions());
        CompanyInventoryPolicyEntity saved;
        if (existing != null) {
            existing.updatePolicy(
                    command.onlineReservationDurationMinutes(),
                    expiryConditions,
                    policyType,
                    command.staffOrderAutoExpire()
            );
            saved = policyRepository.save(existing);
        } else {
            saved = policyRepository.save(new CompanyInventoryPolicyEntity(
                    companyId,
                    command.onlineReservationDurationMinutes(),
                    expiryConditions,
                    policyType,
                    command.staffOrderAutoExpire()
            ));
        }

        auditEventPublisher.record(AuditEventRequest.success(
                companyId,
                principal.principalId(),
                principal.actorType(),
                "COMPANY_INVENTORY_POLICY_UPDATED",
                "CompanyInventoryPolicy",
                saved.getId(),
                before,
                snapshotPolicy(saved),
                ipAddress
        ));
        return toPolicyView(saved);
    }

    private UUID requireActiveCompanyContext(AuthenticatedPrincipal principal) {
        if (principal == null || principal.activeCompanyId() == null) {
            throw new ForbiddenException("COMPANY_CONTEXT_REQUIRED", "An active company context is required");
        }
        tenantContextPort.applyTransactionTenantContext(principal.activeCompanyId());
        return principal.activeCompanyId();
    }

    private CompanyEntity requireActiveCompanyEntity(UUID companyId) {
        CompanyEntity company = companyRepository.findById(companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Company", companyId));
        if (company.getStatus() != CompanyStatus.ACTIVE) {
            throw new BusinessRuleException(
                    "COMPANY_NOT_ACTIVE",
                    "Company must be ACTIVE to perform this operation"
            );
        }
        return company;
    }

    private CompanyView toCompanyView(CompanyEntity entity) {
        return new CompanyView(
                entity.getId(),
                entity.getCompanyCode(),
                entity.getCompanyName(),
                entity.getLegalName(),
                entity.getBusinessRegistrationNumber(),
                entity.getTaxIdentificationNumber(),
                entity.getEmail(),
                entity.getPhoneNumber(),
                entity.getAddress(),
                entity.getDefaultCurrency(),
                entity.getDefaultLanguage(),
                entity.getStatus().name(),
                entity.getCreatedAt()
        );
    }

    private CompanySettingView toSettingView(CompanySettingEntity entity) {
        return new CompanySettingView(
                entity.getId(),
                entity.getCompanyId(),
                entity.getSettingCategory(),
                entity.getSettingKey(),
                entity.getSettingValue(),
                entity.getDescription(),
                entity.getUpdatedByUserId(),
                entity.getUpdatedAt()
        );
    }

    private CompanyInventoryPolicyView toPolicyView(CompanyInventoryPolicyEntity entity) {
        return new CompanyInventoryPolicyView(
                entity.getId(),
                entity.getCompanyId(),
                entity.getOnlineReservationDurationMinutes(),
                entity.getReservationExpiryConditions(),
                entity.getDefaultReservationPolicy().name(),
                entity.isStaffOrderAutoExpire(),
                entity.getUpdatedAt()
        );
    }

    private Map<String, Object> snapshotPolicy(CompanyInventoryPolicyEntity policy) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("onlineReservationDurationMinutes", policy.getOnlineReservationDurationMinutes());
        map.put("defaultReservationPolicy", policy.getDefaultReservationPolicy().name());
        map.put("staffOrderAutoExpire", policy.isStaffOrderAutoExpire());
        return map;
    }

    private String normalizeCode(String value) {
        if (value == null || value.isBlank()) {
            throw new BadRequestException("INVALID_SETTING_IDENTIFIER", "Setting category and key must not be blank");
        }
        return value.trim().toUpperCase(Locale.ROOT);
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}

