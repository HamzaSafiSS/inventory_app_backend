package com.company.inventory.tenant.infrastructure;

import com.company.inventory.audit.application.AuditEventPublisher;
import com.company.inventory.audit.application.AuditEventRequest;
import com.company.inventory.common.api.PagedResponse;
import com.company.inventory.common.exception.BadRequestException;
import com.company.inventory.common.exception.BusinessRuleException;
import com.company.inventory.common.exception.ConflictException;
import com.company.inventory.common.exception.ResourceNotFoundException;
import com.company.inventory.tenant.application.CompanyManagementPort;
import com.company.inventory.tenant.application.CompanyView;
import com.company.inventory.tenant.application.CreateCompanyCommand;
import com.company.inventory.tenant.application.MembershipService;
import com.company.inventory.tenant.application.TenantContextPort;
import com.company.inventory.tenant.application.UpdateCompanyCommand;
import com.company.inventory.tenant.domain.CompanyEntity;
import com.company.inventory.tenant.domain.CompanyInventoryPolicyEntity;
import com.company.inventory.tenant.domain.CompanyStatus;
import com.company.inventory.tenant.domain.ReservationPolicyType;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Service
class JpaCompanyManagementService implements CompanyManagementPort {

    private final CompanyRepository companyRepository;
    private final CompanyInventoryPolicyRepository policyRepository;
    private final MembershipService membershipService;
    private final AuditEventPublisher auditEventPublisher;
    private final TenantContextPort tenantContextPort;

    JpaCompanyManagementService(
            CompanyRepository companyRepository,
            CompanyInventoryPolicyRepository policyRepository,
            MembershipService membershipService,
            AuditEventPublisher auditEventPublisher,
            TenantContextPort tenantContextPort
    ) {
        this.companyRepository = companyRepository;
        this.policyRepository = policyRepository;
        this.membershipService = membershipService;
        this.auditEventPublisher = auditEventPublisher;
        this.tenantContextPort = tenantContextPort;
    }

    @Override
    @Transactional
    public CompanyView createCompany(CreateCompanyCommand command, UUID actorUserId, String ipAddress) {
        tenantContextPort.applyTransactionRlsScope("PLATFORM_ADMIN");
        CompanyEntity saved = persistCompany(command);
        saveDefaultInventoryPolicy(saved.getId());

        auditEventPublisher.record(AuditEventRequest.success(
                saved.getId(),
                actorUserId,
                "SUPER_ADMIN",
                "PLATFORM_COMPANY_CREATED",
                "Company",
                saved.getId(),
                null,
                Map.of("companyCode", saved.getCompanyCode(), "companyName", saved.getCompanyName(), "status", saved.getStatus().name()),
                ipAddress
        ));
        return toView(saved);
    }

    @Override
    @Transactional
    public CompanyView createCompanyForOwner(CreateCompanyCommand command, UUID ownerUserId, String ipAddress) {
        CompanyEntity saved = persistCompany(command);
        tenantContextPort.applyTransactionTenantContext(saved.getId());
        tenantContextPort.applyTransactionUserContext(ownerUserId);
        saveDefaultInventoryPolicy(saved.getId());
        membershipService.provisionOwnerMembership(saved.getId(), ownerUserId, ipAddress);

        auditEventPublisher.record(AuditEventRequest.success(
                saved.getId(),
                ownerUserId,
                "INTERNAL_USER",
                "COMPANY_CREATED",
                "Company",
                saved.getId(),
                null,
                Map.of("companyCode", saved.getCompanyCode(), "companyName", saved.getCompanyName(), "status", saved.getStatus().name()),
                ipAddress
        ));
        return toView(saved);
    }

    private CompanyEntity persistCompany(CreateCompanyCommand command) {
        String code = command.companyCode().trim().toUpperCase(Locale.ROOT);
        if (companyRepository.existsByCompanyCodeIgnoreCase(code)) {
            throw new ConflictException("DUPLICATE_COMPANY_CODE", "Company code already exists: " + code);
        }

        CompanyEntity entity = new CompanyEntity(
                code,
                command.companyName().trim(),
                trimToNull(command.legalName()),
                trimToNull(command.businessRegistrationNumber()),
                trimToNull(command.taxIdentificationNumber()),
                trimToNull(command.email()),
                trimToNull(command.phoneNumber()),
                trimToNull(command.address()),
                command.defaultCurrency() != null && !command.defaultCurrency().isBlank()
                        ? command.defaultCurrency().trim().toUpperCase(Locale.ROOT)
                        : "ETB",
                command.defaultLanguage() != null && !command.defaultLanguage().isBlank()
                        ? command.defaultLanguage().trim().toLowerCase(Locale.ROOT)
                        : "en"
        );
        return companyRepository.save(entity);
    }

    private void saveDefaultInventoryPolicy(UUID companyId) {
        policyRepository.save(new CompanyInventoryPolicyEntity(
                companyId,
                30,
                "Online reservations expire after the configured duration unless confirmed/fulfilled.",
                ReservationPolicyType.FULL_QUANTITY_REQUIRED,
                false
        ));
    }

    @Override
    @Transactional
    public CompanyView updateCompany(UUID companyId, UpdateCompanyCommand command, UUID actorUserId, String ipAddress) {
        tenantContextPort.applyTransactionRlsScope("PLATFORM_ADMIN");
        CompanyEntity entity = companyRepository.findById(companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Company", companyId));

        Map<String, Object> before = new LinkedHashMap<>();
        before.put("companyName", entity.getCompanyName());
        before.put("status", entity.getStatus().name());

        CompanyStatus targetStatus = null;
        if (command.status() != null && !command.status().isBlank()) {
            try {
                targetStatus = CompanyStatus.valueOf(command.status().trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException ex) {
                throw new BadRequestException("INVALID_COMPANY_STATUS", "Invalid company status: " + command.status());
            }
        }

        entity.updateProfile(
                command.companyName(),
                command.legalName(),
                command.businessRegistrationNumber(),
                command.taxIdentificationNumber(),
                command.email(),
                command.phoneNumber(),
                command.address(),
                targetStatus
        );
        CompanyEntity saved = companyRepository.save(entity);
        policyRepository.save(new CompanyInventoryPolicyEntity(
                saved.getId(),
                30,
                "Online reservations expire after the configured duration unless confirmed/fulfilled.",
                ReservationPolicyType.FULL_QUANTITY_REQUIRED,
                false
        ));

        Map<String, Object> after = new LinkedHashMap<>();
        after.put("companyName", saved.getCompanyName());
        after.put("status", saved.getStatus().name());

        auditEventPublisher.record(AuditEventRequest.success(
                saved.getId(),
                actorUserId,
                "SUPER_ADMIN",
                "PLATFORM_COMPANY_UPDATED",
                "Company",
                saved.getId(),
                before,
                after,
                ipAddress
        ));
        return toView(saved);
    }

    @Override
    @Transactional(readOnly = true)
    public CompanyView getCompany(UUID companyId) {
        return companyRepository.findById(companyId)
                .map(this::toView)
                .orElseThrow(() -> new ResourceNotFoundException("Company", companyId));
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<CompanyView> findCompany(UUID companyId) {
        return companyRepository.findById(companyId).map(this::toView);
    }

    @Override
    @Transactional(readOnly = true)
    public CompanyView requireActiveCompany(UUID companyId) {
        CompanyEntity entity = companyRepository.findById(companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Company", companyId));
        if (entity.getStatus() != CompanyStatus.ACTIVE) {
            throw new BusinessRuleException(
                    "COMPANY_NOT_ACTIVE",
                    "Company must be ACTIVE to perform this operation"
            );
        }
        return toView(entity);
    }

    @Override
    @Transactional(readOnly = true)
    public PagedResponse<CompanyView> listCompanies(String search, String status, Pageable pageable) {
        Specification<CompanyEntity> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (status != null && !status.isBlank()) {
                try {
                    CompanyStatus parsed = CompanyStatus.valueOf(status.trim().toUpperCase(Locale.ROOT));
                    predicates.add(cb.equal(root.get("status"), parsed));
                } catch (IllegalArgumentException ex) {
                    throw new BadRequestException("INVALID_COMPANY_STATUS", "Invalid company status filter: " + status);
                }
            }
            if (search != null && !search.isBlank()) {
                String pattern = "%" + search.trim().toLowerCase(Locale.ROOT) + "%";
                predicates.add(cb.or(
                        cb.like(cb.lower(root.get("companyName")), pattern),
                        cb.like(cb.lower(root.get("companyCode")), pattern)
                ));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };
        Page<CompanyView> page = companyRepository.findAll(spec, pageable).map(this::toView);
        return PagedResponse.from(page);
    }

    @Override
    @Transactional(readOnly = true)
    public List<UUID> findActiveCompanyIds() {
        tenantContextPort.applyTransactionRlsScope("PLATFORM_ADMIN");
        return companyRepository.findIdsByStatus(CompanyStatus.ACTIVE);
    }

    @Override
    @Transactional(readOnly = true)
    public InventoryPolicySnapshot getInventoryPolicyForCompany(UUID companyId) {
        tenantContextPort.applyTransactionTenantContext(companyId);
        return policyRepository.findByCompanyId(companyId)
                .map(p -> new InventoryPolicySnapshot(
                        companyId,
                        p.getOnlineReservationDurationMinutes(),
                        p.getDefaultReservationPolicy().name(),
                        p.isStaffOrderAutoExpire()
                ))
                .orElseGet(() -> new InventoryPolicySnapshot(
                        companyId,
                        30,
                        ReservationPolicyType.FULL_QUANTITY_REQUIRED.name(),
                        false
                ));
    }

    private CompanyView toView(CompanyEntity entity) {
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

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}

