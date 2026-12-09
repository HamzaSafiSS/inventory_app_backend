package com.company.inventory.supplier.infrastructure;

import com.company.inventory.audit.application.AuditEventPublisher;
import com.company.inventory.audit.application.AuditEventRequest;
import com.company.inventory.catalog.application.CatalogLookupPort;
import com.company.inventory.catalog.application.CatalogLookupPort.ProductVariantSummary;
import com.company.inventory.common.api.PagedResponse;
import com.company.inventory.common.application.security.AuthenticatedPrincipal;
import com.company.inventory.common.exception.BadRequestException;
import com.company.inventory.common.exception.BusinessRuleException;
import com.company.inventory.common.exception.ConflictException;
import com.company.inventory.common.exception.ForbiddenException;
import com.company.inventory.common.exception.ResourceNotFoundException;
import com.company.inventory.supplier.application.SupplierFilterCriteria;
import com.company.inventory.supplier.application.SupplierService;
import com.company.inventory.supplier.domain.SupplierContactEntity;
import com.company.inventory.supplier.domain.SupplierEntity;
import com.company.inventory.supplier.domain.SupplierProductEntity;
import com.company.inventory.supplier.domain.SupplierStatus;
import com.company.inventory.tenant.application.CompanyManagementPort;
import com.company.inventory.tenant.application.CompanyView;
import com.company.inventory.tenant.application.TenantContextPort;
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
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
class JpaSupplierService implements SupplierService {

    private final SupplierRepository supplierRepository;
    private final SupplierContactRepository contactRepository;
    private final SupplierProductRepository productRepository;
    private final CatalogLookupPort catalogLookupPort;
    private final CompanyManagementPort companyManagementPort;
    private final TenantContextPort tenantContextPort;
    private final AuditEventPublisher auditEventPublisher;

    JpaSupplierService(
            SupplierRepository supplierRepository,
            SupplierContactRepository contactRepository,
            SupplierProductRepository productRepository,
            CatalogLookupPort catalogLookupPort,
            CompanyManagementPort companyManagementPort,
            TenantContextPort tenantContextPort,
            AuditEventPublisher auditEventPublisher
    ) {
        this.supplierRepository = supplierRepository;
        this.contactRepository = contactRepository;
        this.productRepository = productRepository;
        this.catalogLookupPort = catalogLookupPort;
        this.companyManagementPort = companyManagementPort;
        this.tenantContextPort = tenantContextPort;
        this.auditEventPublisher = auditEventPublisher;
    }

    @Override
    @Transactional(readOnly = true)
    public PagedResponse<SupplierView> listSuppliers(
            AuthenticatedPrincipal principal,
            SupplierFilterCriteria criteria,
            Pageable pageable
    ) {
        UUID companyId = prepareTenantContext(principal);
        SupplierFilterCriteria resolved = criteria != null ? criteria : new SupplierFilterCriteria();
        resolved.validateDateRange();

        Specification<SupplierEntity> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("companyId"), companyId));
            SupplierStatus status = parseStatus(resolved.getStatus());
            if (status != null) {
                predicates.add(cb.equal(root.get("status"), status));
            }
            String search = resolved.normalizedSearch();
            if (search != null) {
                String pattern = "%" + search.toLowerCase(Locale.ROOT) + "%";
                predicates.add(cb.or(
                        cb.like(cb.lower(cb.coalesce(root.get("supplierCode"), "")), pattern),
                        cb.like(cb.lower(root.get("supplierName")), pattern),
                        cb.like(cb.lower(cb.coalesce(root.get("email"), "")), pattern),
                        cb.like(cb.lower(cb.coalesce(root.get("phoneNumber"), "")), pattern),
                        cb.like(cb.lower(cb.coalesce(root.get("taxIdentificationNumber"), "")), pattern)
                ));
            }
            if (resolved.getFromDate() != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("createdAt"), resolved.getFromDate()));
            }
            if (resolved.getToDate() != null) {
                predicates.add(cb.lessThanOrEqualTo(root.get("createdAt"), resolved.getToDate()));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };

        Page<SupplierView> page = supplierRepository.findAll(spec, pageable).map(this::toSupplierView);
        return PagedResponse.from(page);
    }

    @Override
    @Transactional
    public SupplierView createSupplier(
            AuthenticatedPrincipal principal,
            CreateSupplierCommand command,
            String ipAddress
    ) {
        UUID companyId = prepareActiveTenantForMutation(principal);
        String code = trimToNull(command.supplierCode());
        if (code != null && supplierRepository.existsByCompanyIdAndSupplierCodeIgnoreCase(companyId, code)) {
            throw new ConflictException("DUPLICATE_SUPPLIER_CODE", "Supplier code already exists: " + code);
        }

        SupplierEntity saved = supplierRepository.save(new SupplierEntity(
                companyId,
                code,
                command.supplierName().trim(),
                trimToNull(command.businessRegistrationNumber()),
                trimToNull(command.taxIdentificationNumber()),
                trimToNull(command.email()),
                trimToNull(command.phoneNumber()),
                trimToNull(command.address())
        ));

        auditEventPublisher.record(AuditEventRequest.success(
                companyId,
                principal.principalId(),
                principal.actorType(),
                "SUPPLIER_CREATED",
                "Supplier",
                saved.getId(),
                null,
                Map.of("supplierName", saved.getSupplierName()),
                ipAddress
        ));
        return toSupplierView(saved);
    }

    @Override
    @Transactional(readOnly = true)
    public SupplierDetailView getSupplier(AuthenticatedPrincipal principal, UUID supplierId) {
        UUID companyId = prepareTenantContext(principal);
        SupplierEntity supplier = requireSupplier(companyId, supplierId);
        List<SupplierContactView> contacts = contactRepository
                .findAllByCompanyIdAndSupplierIdOrderByIsPrimaryContactDescCreatedAtAsc(companyId, supplierId)
                .stream()
                .map(this::toContactView)
                .toList();
        List<SupplierProductView> products = mapProductViews(
                companyId,
                productRepository.findAllByCompanyIdAndSupplierIdOrderByCreatedAtAsc(companyId, supplierId)
        );
        return new SupplierDetailView(
                supplier.getId(),
                supplier.getCompanyId(),
                supplier.getSupplierCode(),
                supplier.getSupplierName(),
                supplier.getBusinessRegistrationNumber(),
                supplier.getTaxIdentificationNumber(),
                supplier.getEmail(),
                supplier.getPhoneNumber(),
                supplier.getAddress(),
                supplier.getStatus().name(),
                contacts,
                products,
                supplier.getCreatedAt(),
                supplier.getUpdatedAt()
        );
    }

    @Override
    @Transactional
    public SupplierView updateSupplier(
            AuthenticatedPrincipal principal,
            UUID supplierId,
            UpdateSupplierCommand command,
            String ipAddress
    ) {
        UUID companyId = prepareActiveTenantForMutation(principal);
        SupplierEntity supplier = requireSupplier(companyId, supplierId);

        boolean clearCode = Boolean.TRUE.equals(command.clearSupplierCode());
        String normalizedCode = trimToNull(command.supplierCode());
        if (!clearCode
                && normalizedCode != null
                && (supplier.getSupplierCode() == null || !normalizedCode.equalsIgnoreCase(supplier.getSupplierCode()))
                && supplierRepository.existsByCompanyIdAndSupplierCodeIgnoreCase(companyId, normalizedCode)) {
            throw new ConflictException("DUPLICATE_SUPPLIER_CODE", "Supplier code already exists: " + normalizedCode);
        }

        SupplierStatus targetStatus = parseStatus(command.status());
        Map<String, Object> before = snapshotSupplier(supplier);
        supplier.update(
                normalizedCode,
                clearCode,
                command.supplierName(),
                command.businessRegistrationNumber(),
                command.taxIdentificationNumber(),
                command.email(),
                command.phoneNumber(),
                command.address(),
                targetStatus
        );
        SupplierEntity saved = supplierRepository.save(supplier);

        auditEventPublisher.record(AuditEventRequest.success(
                companyId,
                principal.principalId(),
                principal.actorType(),
                "SUPPLIER_UPDATED",
                "Supplier",
                saved.getId(),
                before,
                snapshotSupplier(saved),
                ipAddress
        ));
        return toSupplierView(saved);
    }

    @Override
    @Transactional
    public SupplierView updateSupplierStatus(
            AuthenticatedPrincipal principal,
            UUID supplierId,
            String targetStatus,
            String ipAddress
    ) {
        SupplierStatus parsed = parseRequiredStatus(targetStatus);
        return updateSupplier(
                principal,
                supplierId,
                new UpdateSupplierCommand(null, Boolean.FALSE, null, null, null, null, null, null, parsed.name()),
                ipAddress
        );
    }

    @Override
    @Transactional(readOnly = true)
    public List<SupplierContactView> listSupplierContacts(AuthenticatedPrincipal principal, UUID supplierId) {
        UUID companyId = prepareTenantContext(principal);
        requireSupplier(companyId, supplierId);
        return contactRepository
                .findAllByCompanyIdAndSupplierIdOrderByIsPrimaryContactDescCreatedAtAsc(companyId, supplierId)
                .stream()
                .map(this::toContactView)
                .toList();
    }

    @Override
    @Transactional
    public SupplierContactView addSupplierContact(
            AuthenticatedPrincipal principal,
            UUID supplierId,
            CreateSupplierContactCommand command,
            String ipAddress
    ) {
        UUID companyId = prepareActiveTenantForMutation(principal);
        requireSupplier(companyId, supplierId);

        boolean isPrimaryContact = Boolean.TRUE.equals(command.isPrimaryContact());
        if (isPrimaryContact) {
            clearExistingPrimaryContact(companyId, supplierId, null);
        }

        SupplierContactEntity saved = contactRepository.save(new SupplierContactEntity(
                companyId,
                supplierId,
                command.contactName().trim(),
                trimToNull(command.email()),
                trimToNull(command.phoneNumber()),
                trimToNull(command.position()),
                isPrimaryContact
        ));

        auditEventPublisher.record(AuditEventRequest.success(
                companyId,
                principal.principalId(),
                principal.actorType(),
                "SUPPLIER_CONTACT_ADDED",
                "SupplierContact",
                saved.getId(),
                null,
                Map.of("supplierId", supplierId, "contactName", saved.getContactName()),
                ipAddress
        ));
        return toContactView(saved);
    }

    @Override
    @Transactional
    public SupplierContactView updateSupplierContact(
            AuthenticatedPrincipal principal,
            UUID supplierId,
            UUID contactId,
            UpdateSupplierContactCommand command,
            String ipAddress
    ) {
        UUID companyId = prepareActiveTenantForMutation(principal);
        requireSupplier(companyId, supplierId);
        SupplierContactEntity contact = contactRepository.findByIdAndCompanyIdAndSupplierId(contactId, companyId, supplierId)
                .orElseThrow(() -> new ResourceNotFoundException("SupplierContact", contactId));

        SupplierStatus targetStatus = parseStatus(command.status());
        SupplierStatus effectiveStatus = targetStatus != null ? targetStatus : contact.getStatus();
        if (Boolean.TRUE.equals(command.isPrimaryContact()) && effectiveStatus != SupplierStatus.ACTIVE) {
            throw new BusinessRuleException(
                    "INACTIVE_PRIMARY_CONTACT",
                    "An inactive supplier contact cannot be marked as primary"
            );
        }
        if (Boolean.TRUE.equals(command.isPrimaryContact())) {
            clearExistingPrimaryContact(companyId, supplierId, contactId);
        }

        contact.update(
                command.contactName(),
                command.email(),
                command.phoneNumber(),
                command.position(),
                command.isPrimaryContact(),
                targetStatus
        );
        SupplierContactEntity saved = contactRepository.save(contact);

        auditEventPublisher.record(AuditEventRequest.success(
                companyId,
                principal.principalId(),
                principal.actorType(),
                "SUPPLIER_CONTACT_UPDATED",
                "SupplierContact",
                saved.getId(),
                null,
                Map.of(
                        "supplierId", supplierId,
                        "isPrimaryContact", saved.isPrimaryContact(),
                        "status", saved.getStatus().name()
                ),
                ipAddress
        ));
        return toContactView(saved);
    }

    @Override
    @Transactional(readOnly = true)
    public List<SupplierProductView> listSupplierProducts(AuthenticatedPrincipal principal, UUID supplierId) {
        UUID companyId = prepareTenantContext(principal);
        requireSupplier(companyId, supplierId);
        List<SupplierProductEntity> mappings =
                productRepository.findAllByCompanyIdAndSupplierIdOrderByCreatedAtAsc(companyId, supplierId);
        return mapProductViews(companyId, mappings);
    }

    @Override
    @Transactional
    public SupplierProductView addSupplierProduct(
            AuthenticatedPrincipal principal,
            UUID supplierId,
            CreateSupplierProductCommand command,
            String ipAddress
    ) {
        UUID companyId = prepareActiveTenantForMutation(principal);
        CompanyView company = companyManagementPort.requireActiveCompany(companyId);
        SupplierEntity supplier = requireSupplier(companyId, supplierId);
        if (supplier.getStatus() != SupplierStatus.ACTIVE) {
            throw new BusinessRuleException(
                    "SUPPLIER_NOT_ACTIVE",
                    "Cannot link a product variant to an inactive supplier"
            );
        }

        ProductVariantSummary variant = catalogLookupPort.requireActiveVariant(companyId, command.productVariantId());
        if (productRepository.existsByCompanyIdAndSupplierIdAndProductVariantId(
                companyId, supplierId, variant.variantId())) {
            throw new ConflictException(
                    "DUPLICATE_SUPPLIER_PRODUCT",
                    "Product variant is already mapped to this supplier"
            );
        }

        String currency = resolveValidatedCurrency(command.currency(), company.defaultCurrency());
        SupplierProductEntity saved = productRepository.save(new SupplierProductEntity(
                companyId,
                supplierId,
                variant.variantId(),
                trimToNull(command.supplierSku()),
                command.lastPurchasePrice(),
                currency,
                Boolean.TRUE.equals(command.isPreferredSupplier())
        ));

        auditEventPublisher.record(AuditEventRequest.success(
                companyId,
                principal.principalId(),
                principal.actorType(),
                "SUPPLIER_PRODUCT_ADDED",
                "SupplierProduct",
                saved.getId(),
                null,
                Map.of("supplierId", supplierId, "productVariantId", variant.variantId(), "sku", variant.sku()),
                ipAddress
        ));
        return toProductView(saved, variant);
    }

    @Override
    @Transactional
    public SupplierProductView updateSupplierProduct(
            AuthenticatedPrincipal principal,
            UUID supplierId,
            UUID mappingId,
            UpdateSupplierProductCommand command,
            String ipAddress
    ) {
        UUID companyId = prepareActiveTenantForMutation(principal);
        CompanyView company = companyManagementPort.requireActiveCompany(companyId);
        SupplierEntity supplier = requireSupplier(companyId, supplierId);
        SupplierProductEntity mapping = productRepository
                .findByIdAndCompanyIdAndSupplierId(mappingId, companyId, supplierId)
                .orElseThrow(() -> new ResourceNotFoundException("SupplierProduct", mappingId));

        SupplierStatus targetStatus = parseStatus(command.status());
        if (targetStatus == SupplierStatus.ACTIVE && mapping.getStatus() != SupplierStatus.ACTIVE) {
            if (supplier.getStatus() != SupplierStatus.ACTIVE) {
                throw new BusinessRuleException("SUPPLIER_NOT_ACTIVE", "Cannot activate mapping for inactive supplier");
            }
            catalogLookupPort.requireActiveVariant(companyId, mapping.getProductVariantId());
        }

        String requestedCurrency = trimToNull(command.currency());
        String validatedCurrency = requestedCurrency != null
                ? resolveValidatedCurrency(requestedCurrency, company.defaultCurrency())
                : null;

        mapping.update(
                command.supplierSku(),
                Boolean.TRUE.equals(command.clearSupplierSku()),
                command.lastPurchasePrice(),
                Boolean.TRUE.equals(command.clearLastPurchasePrice()),
                validatedCurrency,
                command.isPreferredSupplier(),
                targetStatus
        );
        SupplierProductEntity saved = productRepository.save(mapping);

        auditEventPublisher.record(AuditEventRequest.success(
                companyId,
                principal.principalId(),
                principal.actorType(),
                "SUPPLIER_PRODUCT_UPDATED",
                "SupplierProduct",
                saved.getId(),
                null,
                Map.of(
                        "supplierId", supplierId,
                        "productVariantId", saved.getProductVariantId(),
                        "status", saved.getStatus().name()
                ),
                ipAddress
        ));
        ProductVariantSummary variant = catalogLookupPort.findVariant(companyId, saved.getProductVariantId()).orElse(null);
        return toProductView(saved, variant);
    }

    @Override
    @Transactional
    public void removeSupplierProduct(
            AuthenticatedPrincipal principal,
            UUID supplierId,
            UUID mappingId,
            String ipAddress
    ) {
        UUID companyId = prepareActiveTenantForMutation(principal);
        requireSupplier(companyId, supplierId);
        SupplierProductEntity mapping = productRepository
                .findByIdAndCompanyIdAndSupplierId(mappingId, companyId, supplierId)
                .orElseThrow(() -> new ResourceNotFoundException("SupplierProduct", mappingId));
        productRepository.delete(mapping);

        auditEventPublisher.record(AuditEventRequest.success(
                companyId,
                principal.principalId(),
                principal.actorType(),
                "SUPPLIER_PRODUCT_REMOVED",
                "SupplierProduct",
                mapping.getId(),
                Map.of("supplierId", supplierId, "productVariantId", mapping.getProductVariantId()),
                null,
                ipAddress
        ));
    }

    private List<SupplierProductView> mapProductViews(UUID companyId, List<SupplierProductEntity> mappings) {
        if (mappings.isEmpty()) {
            return List.of();
        }
        Set<UUID> variantIds = mappings.stream()
                .map(SupplierProductEntity::getProductVariantId)
                .collect(Collectors.toSet());
        Map<UUID, ProductVariantSummary> variantsById = catalogLookupPort.findVariants(companyId, variantIds);
        return mappings.stream()
                .map(mapping -> toProductView(mapping, variantsById.get(mapping.getProductVariantId())))
                .toList();
    }

    private void clearExistingPrimaryContact(UUID companyId, UUID supplierId, UUID excludeContactId) {
        contactRepository.findByCompanyIdAndSupplierIdAndIsPrimaryContactTrue(companyId, supplierId)
                .filter(existing -> excludeContactId == null || !existing.getId().equals(excludeContactId))
                .ifPresent(existing -> {
                    existing.clearPrimaryContact();
                    contactRepository.save(existing);
                    contactRepository.flush();
                });
    }

    private String resolveValidatedCurrency(String rawCurrency, String companyCurrency) {
        String trimmed = trimToNull(rawCurrency);
        if (trimmed == null) {
            return companyCurrency;
        }
        if (!companyCurrency.equalsIgnoreCase(trimmed)) {
            throw new BusinessRuleException(
                    "UNSUPPORTED_CURRENCY",
                    "Supplier product currency must match company default currency: " + companyCurrency
            );
        }
        return companyCurrency;
    }

    private UUID prepareTenantContext(AuthenticatedPrincipal principal) {
        UUID companyId = requireCompanyId(principal);
        tenantContextPort.applyTransactionTenantContext(companyId);
        return companyId;
    }

    private UUID prepareActiveTenantForMutation(AuthenticatedPrincipal principal) {
        UUID companyId = requireCompanyId(principal);
        companyManagementPort.requireActiveCompany(companyId);
        tenantContextPort.applyTransactionTenantContext(companyId);
        return companyId;
    }

    private UUID requireCompanyId(AuthenticatedPrincipal principal) {
        if (principal == null || principal.activeCompanyId() == null) {
            throw new ForbiddenException("COMPANY_CONTEXT_REQUIRED", "An active company context is required");
        }
        return principal.activeCompanyId();
    }

    private SupplierEntity requireSupplier(UUID companyId, UUID supplierId) {
        return supplierRepository.findByIdAndCompanyId(supplierId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Supplier", supplierId));
    }

    private SupplierStatus parseStatus(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return SupplierStatus.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException("INVALID_SUPPLIER_STATUS", "Invalid supplier status: " + raw);
        }
    }

    private SupplierStatus parseRequiredStatus(String raw) {
        SupplierStatus parsed = parseStatus(raw);
        if (parsed == null) {
            throw new BadRequestException("INVALID_SUPPLIER_STATUS", "Target supplier status is required");
        }
        return parsed;
    }

    private Map<String, Object> snapshotSupplier(SupplierEntity entity) {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("supplierName", entity.getSupplierName());
        snapshot.put("status", entity.getStatus().name());
        return snapshot;
    }

    private SupplierView toSupplierView(SupplierEntity entity) {
        return new SupplierView(
                entity.getId(),
                entity.getCompanyId(),
                entity.getSupplierCode(),
                entity.getSupplierName(),
                entity.getBusinessRegistrationNumber(),
                entity.getTaxIdentificationNumber(),
                entity.getEmail(),
                entity.getPhoneNumber(),
                entity.getAddress(),
                entity.getStatus().name(),
                entity.getCreatedAt(),
                entity.getUpdatedAt()
        );
    }

    private SupplierContactView toContactView(SupplierContactEntity entity) {
        return new SupplierContactView(
                entity.getId(),
                entity.getCompanyId(),
                entity.getSupplierId(),
                entity.getContactName(),
                entity.getEmail(),
                entity.getPhoneNumber(),
                entity.getPosition(),
                entity.isPrimaryContact(),
                entity.getStatus().name(),
                entity.getCreatedAt(),
                entity.getUpdatedAt()
        );
    }

    private SupplierProductView toProductView(SupplierProductEntity entity, ProductVariantSummary variant) {
        return new SupplierProductView(
                entity.getId(),
                entity.getCompanyId(),
                entity.getSupplierId(),
                entity.getProductVariantId(),
                variant != null ? variant.sku() : null,
                variant != null ? variant.variantName() : null,
                variant != null ? variant.productName() : null,
                entity.getSupplierSku(),
                entity.getLastPurchasePrice(),
                entity.getCurrency(),
                entity.isPreferredSupplier(),
                entity.getStatus().name(),
                entity.getCreatedAt(),
                entity.getUpdatedAt()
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

