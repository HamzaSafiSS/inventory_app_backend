package com.company.inventory.customer.infrastructure;

import com.company.inventory.audit.application.AuditEventPublisher;
import com.company.inventory.audit.application.AuditEventRequest;
import com.company.inventory.common.api.PagedResponse;
import com.company.inventory.common.application.security.AuthenticatedPrincipal;
import com.company.inventory.common.exception.BadRequestException;
import com.company.inventory.common.exception.BusinessRuleException;
import com.company.inventory.common.exception.ConflictException;
import com.company.inventory.common.exception.ForbiddenException;
import com.company.inventory.common.exception.ResourceNotFoundException;
import com.company.inventory.customer.application.CustomerAdminService;
import com.company.inventory.customer.application.CustomerFilterCriteria;
import com.company.inventory.customer.application.CustomerLookupPort;
import com.company.inventory.customer.domain.CustomerAccountEntity;
import com.company.inventory.customer.domain.CustomerAccountLinkEntity;
import com.company.inventory.customer.domain.CustomerAddressEntity;
import com.company.inventory.customer.domain.CustomerAddressType;
import com.company.inventory.customer.domain.CustomerContactEntity;
import com.company.inventory.customer.domain.CustomerEntity;
import com.company.inventory.customer.domain.CustomerLinkStatus;
import com.company.inventory.customer.domain.CustomerRecordStatus;
import com.company.inventory.customer.domain.CustomerStatus;
import com.company.inventory.customer.domain.CustomerType;
import com.company.inventory.tenant.application.CompanyManagementPort;
import com.company.inventory.tenant.application.TenantContextPort;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Service
class JpaCustomerAdminService implements CustomerAdminService, CustomerLookupPort {

    private final CustomerRepository customerRepository;
    private final CustomerAddressRepository addressRepository;
    private final CustomerContactRepository contactRepository;
    private final CustomerAccountRepository customerAccountRepository;
    private final CustomerAccountLinkRepository customerAccountLinkRepository;
    private final CompanyManagementPort companyManagementPort;
    private final TenantContextPort tenantContextPort;
    private final AuditEventPublisher auditEventPublisher;

    JpaCustomerAdminService(
            CustomerRepository customerRepository,
            CustomerAddressRepository addressRepository,
            CustomerContactRepository contactRepository,
            CustomerAccountRepository customerAccountRepository,
            CustomerAccountLinkRepository customerAccountLinkRepository,
            CompanyManagementPort companyManagementPort,
            TenantContextPort tenantContextPort,
            AuditEventPublisher auditEventPublisher
    ) {
        this.customerRepository = customerRepository;
        this.addressRepository = addressRepository;
        this.contactRepository = contactRepository;
        this.customerAccountRepository = customerAccountRepository;
        this.customerAccountLinkRepository = customerAccountLinkRepository;
        this.companyManagementPort = companyManagementPort;
        this.tenantContextPort = tenantContextPort;
        this.auditEventPublisher = auditEventPublisher;
    }

    @Override
    @Transactional(readOnly = true)
    public PagedResponse<CustomerView> listCompanyCustomers(
            AuthenticatedPrincipal principal,
            CustomerFilterCriteria criteria,
            Pageable pageable
    ) {
        UUID companyId = prepareTenantContext(principal);
        CustomerFilterCriteria resolved = criteria != null ? criteria : new CustomerFilterCriteria();
        resolved.validateDateRange();

        Specification<CustomerEntity> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("companyId"), companyId));
            CustomerStatus status = parseCustomerStatus(resolved.getStatus());
            if (status != null) {
                predicates.add(cb.equal(root.get("status"), status));
            }
            CustomerType type = parseCustomerType(resolved.getCustomerType());
            if (type != null) {
                predicates.add(cb.equal(root.get("customerType"), type));
            }
            String search = resolved.normalizedSearch();
            if (search != null) {
                String pattern = "%" + search.toLowerCase(Locale.ROOT) + "%";
                predicates.add(cb.or(
                        cb.like(cb.lower(root.get("customerName")), pattern),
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

        Page<CustomerView> page = customerRepository.findAll(spec, pageable).map(this::toCustomerView);
        return PagedResponse.from(page);
    }

    @Override
    @Transactional
    public CustomerView createCompanyCustomer(
            AuthenticatedPrincipal principal,
            CreateCustomerCommand command,
            String ipAddress
    ) {
        UUID companyId = prepareActiveTenantForMutation(principal);
        CustomerType type = parseCustomerTypeOrDefault(command.customerType(), CustomerType.INDIVIDUAL);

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
                Map.of("customerName", saved.getCustomerName(), "customerType", saved.getCustomerType().name()),
                ipAddress
        ));
        return toCustomerView(saved);
    }

    @Override
    @Transactional(readOnly = true)
    public CustomerView getCompanyCustomer(AuthenticatedPrincipal principal, UUID customerId) {
        UUID companyId = prepareTenantContext(principal);
        return toCustomerView(requireCustomerEntity(companyId, customerId));
    }

    @Override
    @Transactional(readOnly = true)
    public CustomerDetailView getCompanyCustomerDetail(AuthenticatedPrincipal principal, UUID customerId) {
        UUID companyId = prepareTenantContext(principal);
        CustomerEntity customer = requireCustomerEntity(companyId, customerId);
        List<CustomerAddressView> addresses = addressRepository
                .findAllByCompanyIdAndCustomerIdOrderByIsDefaultDescCreatedAtAsc(companyId, customerId)
                .stream()
                .map(this::toAddressView)
                .toList();
        List<CustomerContactView> contacts = contactRepository
                .findAllByCompanyIdAndCustomerIdOrderByIsPrimaryContactDescCreatedAtAsc(companyId, customerId)
                .stream()
                .map(this::toContactView)
                .toList();
        return new CustomerDetailView(
                customer.getId(),
                customer.getCompanyId(),
                customer.getCustomerType().name(),
                customer.getCustomerName(),
                customer.getEmail(),
                customer.getPhoneNumber(),
                customer.getTaxIdentificationNumber(),
                customer.getStatus().name(),
                addresses,
                contacts,
                customer.getCreatedAt(),
                customer.getUpdatedAt()
        );
    }

    @Override
    @Transactional
    public CustomerView updateCompanyCustomer(
            AuthenticatedPrincipal principal,
            UUID customerId,
            UpdateCustomerCommand command,
            String ipAddress
    ) {
        UUID companyId = prepareActiveTenantForMutation(principal);
        CustomerEntity customer = requireCustomerEntity(companyId, customerId);

        CustomerType targetType = parseCustomerType(command.customerType());
        CustomerStatus targetStatus = parseCustomerStatus(command.status());

        Map<String, Object> before = snapshotCustomer(customer);
        customer.update(
                targetType,
                command.customerName(),
                command.email(),
                command.phoneNumber(),
                command.taxIdentificationNumber(),
                targetStatus
        );
        CustomerEntity saved = customerRepository.save(customer);

        auditEventPublisher.record(AuditEventRequest.success(
                companyId,
                principal.principalId(),
                principal.actorType(),
                "CUSTOMER_UPDATED",
                "Customer",
                saved.getId(),
                before,
                snapshotCustomer(saved),
                ipAddress
        ));
        return toCustomerView(saved);
    }

    @Override
    @Transactional
    public CustomerView updateCustomerStatus(
            AuthenticatedPrincipal principal,
            UUID customerId,
            String targetStatus,
            String ipAddress
    ) {
        CustomerStatus parsed = parseCustomerStatus(targetStatus);
        if (parsed == null) {
            throw new BadRequestException("INVALID_CUSTOMER_STATUS", "Target customer status is required");
        }
        return updateCompanyCustomer(
                principal,
                customerId,
                new UpdateCustomerCommand(null, null, null, null, null, parsed.name()),
                ipAddress
        );
    }

    @Override
    @Transactional(readOnly = true)
    public List<CustomerAddressView> listCustomerAddresses(AuthenticatedPrincipal principal, UUID customerId) {
        UUID companyId = prepareTenantContext(principal);
        requireCustomerEntity(companyId, customerId);
        return addressRepository
                .findAllByCompanyIdAndCustomerIdOrderByIsDefaultDescCreatedAtAsc(companyId, customerId)
                .stream()
                .map(this::toAddressView)
                .toList();
    }

    @Override
    @Transactional
    public CustomerAddressView addCustomerAddress(
            AuthenticatedPrincipal principal,
            UUID customerId,
            CreateCustomerAddressCommand command,
            String ipAddress
    ) {
        UUID companyId = prepareActiveTenantForMutation(principal);
        requireCustomerEntity(companyId, customerId);
        CustomerAddressType addressType = parseAddressTypeOrDefault(command.addressType(), CustomerAddressType.DELIVERY);

        boolean isDefault = Boolean.TRUE.equals(command.isDefault());
        if (isDefault) {
            clearExistingDefaultAddress(companyId, customerId, null);
        }

        CustomerAddressEntity saved = addressRepository.save(new CustomerAddressEntity(
                companyId,
                customerId,
                addressType,
                command.country(),
                trimToNull(command.region()),
                command.city().trim(),
                trimToNull(command.subCity()),
                trimToNull(command.street()),
                trimToNull(command.addressDescription()),
                isDefault
        ));

        auditEventPublisher.record(AuditEventRequest.success(
                companyId,
                principal.principalId(),
                principal.actorType(),
                "CUSTOMER_ADDRESS_ADDED",
                "CustomerAddress",
                saved.getId(),
                null,
                Map.of("customerId", customerId, "addressType", saved.getAddressType().name(), "city", saved.getCity()),
                ipAddress
        ));
        return toAddressView(saved);
    }

    @Override
    @Transactional
    public CustomerAddressView updateCustomerAddress(
            AuthenticatedPrincipal principal,
            UUID customerId,
            UUID addressId,
            UpdateCustomerAddressCommand command,
            String ipAddress
    ) {
        UUID companyId = prepareActiveTenantForMutation(principal);
        requireCustomerEntity(companyId, customerId);
        CustomerAddressEntity address = addressRepository.findByIdAndCompanyIdAndCustomerId(addressId, companyId, customerId)
                .orElseThrow(() -> new ResourceNotFoundException("CustomerAddress", addressId));

        CustomerAddressType addressType = parseAddressType(command.addressType());
        CustomerRecordStatus targetStatus = parseRecordStatus(command.status());
        CustomerRecordStatus effectiveStatus = targetStatus != null ? targetStatus : address.getStatus();

        if (Boolean.TRUE.equals(command.isDefault()) && effectiveStatus != CustomerRecordStatus.ACTIVE) {
            throw new BusinessRuleException(
                    "INACTIVE_DEFAULT_ADDRESS",
                    "An inactive address cannot be set as the default address"
            );
        }
        if (Boolean.TRUE.equals(command.isDefault())) {
            clearExistingDefaultAddress(companyId, customerId, addressId);
        }

        address.update(
                addressType,
                command.country(),
                command.region(),
                command.city(),
                command.subCity(),
                command.street(),
                command.addressDescription(),
                command.isDefault(),
                targetStatus
        );
        CustomerAddressEntity saved = addressRepository.save(address);

        auditEventPublisher.record(AuditEventRequest.success(
                companyId,
                principal.principalId(),
                principal.actorType(),
                "CUSTOMER_ADDRESS_UPDATED",
                "CustomerAddress",
                saved.getId(),
                null,
                Map.of(
                        "customerId", customerId,
                        "isDefault", saved.isDefault(),
                        "status", saved.getStatus().name()
                ),
                ipAddress
        ));
        return toAddressView(saved);
    }

    @Override
    @Transactional(readOnly = true)
    public List<CustomerContactView> listCustomerContacts(AuthenticatedPrincipal principal, UUID customerId) {
        UUID companyId = prepareTenantContext(principal);
        requireCustomerEntity(companyId, customerId);
        return contactRepository
                .findAllByCompanyIdAndCustomerIdOrderByIsPrimaryContactDescCreatedAtAsc(companyId, customerId)
                .stream()
                .map(this::toContactView)
                .toList();
    }

    @Override
    @Transactional
    public CustomerContactView addCustomerContact(
            AuthenticatedPrincipal principal,
            UUID customerId,
            CreateCustomerContactCommand command,
            String ipAddress
    ) {
        UUID companyId = prepareActiveTenantForMutation(principal);
        requireCustomerEntity(companyId, customerId);

        boolean isPrimaryContact = Boolean.TRUE.equals(command.isPrimaryContact());
        if (isPrimaryContact) {
            clearExistingPrimaryContact(companyId, customerId, null);
        }

        CustomerContactEntity saved = contactRepository.save(new CustomerContactEntity(
                companyId,
                customerId,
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
                "CUSTOMER_CONTACT_ADDED",
                "CustomerContact",
                saved.getId(),
                null,
                Map.of("customerId", customerId, "contactName", saved.getContactName()),
                ipAddress
        ));
        return toContactView(saved);
    }

    @Override
    @Transactional
    public CustomerContactView updateCustomerContact(
            AuthenticatedPrincipal principal,
            UUID customerId,
            UUID contactId,
            UpdateCustomerContactCommand command,
            String ipAddress
    ) {
        UUID companyId = prepareActiveTenantForMutation(principal);
        requireCustomerEntity(companyId, customerId);
        CustomerContactEntity contact = contactRepository.findByIdAndCompanyIdAndCustomerId(contactId, companyId, customerId)
                .orElseThrow(() -> new ResourceNotFoundException("CustomerContact", contactId));

        CustomerRecordStatus targetStatus = parseRecordStatus(command.status());
        CustomerRecordStatus effectiveStatus = targetStatus != null ? targetStatus : contact.getStatus();

        if (Boolean.TRUE.equals(command.isPrimaryContact()) && effectiveStatus != CustomerRecordStatus.ACTIVE) {
            throw new BusinessRuleException(
                    "INACTIVE_PRIMARY_CONTACT",
                    "An inactive contact cannot be marked as primary contact"
            );
        }
        if (Boolean.TRUE.equals(command.isPrimaryContact())) {
            clearExistingPrimaryContact(companyId, customerId, contactId);
        }

        contact.update(
                command.contactName(),
                command.email(),
                command.phoneNumber(),
                command.position(),
                command.isPrimaryContact(),
                targetStatus
        );
        CustomerContactEntity saved = contactRepository.save(contact);

        auditEventPublisher.record(AuditEventRequest.success(
                companyId,
                principal.principalId(),
                principal.actorType(),
                "CUSTOMER_CONTACT_UPDATED",
                "CustomerContact",
                saved.getId(),
                null,
                Map.of(
                        "customerId", customerId,
                        "isPrimaryContact", saved.isPrimaryContact(),
                        "status", saved.getStatus().name()
                ),
                ipAddress
        ));
        return toContactView(saved);
    }

    @Override
    @Transactional
    public CustomerPortalLinkView linkPortalAccountToCustomer(
            AuthenticatedPrincipal principal,
            UUID customerId,
            LinkPortalAccountCommand command,
            String ipAddress
    ) {
        UUID companyId = prepareActiveTenantForMutation(principal);
        CustomerEntity customer = requireCustomerEntity(companyId, customerId);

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
            throw new ConflictException(
                    "CUSTOMER_ACCOUNT_ALREADY_LINKED",
                    "Portal account is already linked to this customer"
            );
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

    // CustomerLookupPort
    @Override
    @Transactional(readOnly = true)
    public Optional<CustomerSummary> findCustomer(UUID companyId, UUID customerId) {
        tenantContextPort.applyTransactionTenantContext(companyId);
        return customerRepository.findByIdAndCompanyId(customerId, companyId).map(this::toSummary);
    }

    @Override
    @Transactional(readOnly = true)
    public CustomerSummary requireCustomer(UUID companyId, UUID customerId) {
        return findCustomer(companyId, customerId)
                .orElseThrow(() -> new ResourceNotFoundException("Customer", customerId));
    }

    @Override
    @Transactional(readOnly = true)
    public CustomerSummary requireActiveCustomer(UUID companyId, UUID customerId) {
        CustomerSummary summary = requireCustomer(companyId, customerId);
        if (!CustomerStatus.ACTIVE.name().equals(summary.status())) {
            throw new BusinessRuleException("CUSTOMER_NOT_ACTIVE", "Customer must be ACTIVE");
        }
        return summary;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<CustomerAddressSummary> findAddress(UUID companyId, UUID customerId, UUID addressId) {
        tenantContextPort.applyTransactionTenantContext(companyId);
        return addressRepository.findByIdAndCompanyIdAndCustomerId(addressId, companyId, customerId)
                .map(addr -> new CustomerAddressSummary(
                        addr.getId(),
                        addr.getCompanyId(),
                        addr.getCustomerId(),
                        addr.getAddressType().name(),
                        addr.getCountry(),
                        addr.getRegion(),
                        addr.getCity(),
                        addr.getSubCity(),
                        addr.getStreet(),
                        addr.getAddressDescription(),
                        addr.isDefault(),
                        addr.getStatus().name()
                ));
    }

    @Override
    @Transactional(readOnly = true)
    public CustomerPortalLinkSummary requireActivePortalCustomerLink(UUID customerAccountId, UUID customerId) {
        tenantContextPort.applyTransactionCustomerAccountContext(customerAccountId);
        tenantContextPort.applyTransactionRlsScope("CUSTOMER_PORTAL");
        CustomerAccountLinkEntity link = customerAccountLinkRepository
                .findByCustomerAccountIdAndCustomerIdAndLinkStatus(
                        customerAccountId, customerId, CustomerLinkStatus.ACTIVE)
                .orElseThrow(() -> new ForbiddenException(
                        "CUSTOMER_ACCESS_DENIED",
                        "You do not have access to this customer record"
                ));
        tenantContextPort.applyTransactionTenantContext(link.getCompanyId());
        CustomerEntity customer = requireCustomerEntity(link.getCompanyId(), customerId);
        if (customer.getStatus() != CustomerStatus.ACTIVE) {
            throw new BusinessRuleException("CUSTOMER_NOT_ACTIVE", "Customer must be ACTIVE");
        }
        return new CustomerPortalLinkSummary(
                customerAccountId,
                customer.getId(),
                customer.getCompanyId(),
                customer.getCustomerName(),
                customer.getCustomerType().name(),
                customer.getStatus().name()
        );
    }

    @Override
    @Transactional(readOnly = true)
    public List<UUID> findLinkedCustomerIds(UUID customerAccountId) {
        tenantContextPort.applyTransactionCustomerAccountContext(customerAccountId);
        tenantContextPort.applyTransactionRlsScope("CUSTOMER_PORTAL");
        return customerAccountLinkRepository
                .findAllByCustomerAccountIdAndLinkStatusOrderByLinkedAtAsc(
                        customerAccountId, CustomerLinkStatus.ACTIVE)
                .stream()
                .map(CustomerAccountLinkEntity::getCustomerId)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<CustomerPortalLinkSummary> findActivePortalLinks(UUID customerAccountId) {
        tenantContextPort.applyTransactionCustomerAccountContext(customerAccountId);
        tenantContextPort.applyTransactionRlsScope("CUSTOMER_PORTAL");
        List<CustomerAccountLinkEntity> links = customerAccountLinkRepository
                .findAllByCustomerAccountIdAndLinkStatusOrderByLinkedAtAsc(
                        customerAccountId, CustomerLinkStatus.ACTIVE);
        if (links.isEmpty()) {
            return List.of();
        }
        Map<UUID, CustomerPortalLinkSummary> activeByCustomerId = new LinkedHashMap<>();
        for (CustomerAccountLinkEntity link : links) {
            if (activeByCustomerId.containsKey(link.getCustomerId())) {
                continue;
            }
            tenantContextPort.applyTransactionTenantContext(link.getCompanyId());
            customerRepository.findByIdAndCompanyId(link.getCustomerId(), link.getCompanyId())
                    .filter(customer -> customer.getStatus() == CustomerStatus.ACTIVE)
                    .ifPresent(customer -> activeByCustomerId.put(
                            customer.getId(),
                            new CustomerPortalLinkSummary(
                                    customerAccountId,
                                    customer.getId(),
                                    customer.getCompanyId(),
                                    customer.getCustomerName(),
                                    customer.getCustomerType().name(),
                                    customer.getStatus().name()
                            )
                    ));
        }
        return List.copyOf(activeByCustomerId.values());
    }

    private void clearExistingDefaultAddress(UUID companyId, UUID customerId, UUID excludeAddressId) {
        addressRepository.findByCompanyIdAndCustomerIdAndIsDefaultTrue(companyId, customerId)
                .filter(existing -> excludeAddressId == null || !existing.getId().equals(excludeAddressId))
                .ifPresent(existing -> {
                    existing.clearDefault();
                    addressRepository.save(existing);
                    addressRepository.flush();
                });
    }

    private void clearExistingPrimaryContact(UUID companyId, UUID customerId, UUID excludeContactId) {
        contactRepository.findByCompanyIdAndCustomerIdAndIsPrimaryContactTrue(companyId, customerId)
                .filter(existing -> excludeContactId == null || !existing.getId().equals(excludeContactId))
                .ifPresent(existing -> {
                    existing.clearPrimaryContact();
                    contactRepository.save(existing);
                    contactRepository.flush();
                });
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

    private CustomerEntity requireCustomerEntity(UUID companyId, UUID customerId) {
        return customerRepository.findByIdAndCompanyId(customerId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Customer", customerId));
    }

    private CustomerType parseCustomerType(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return CustomerType.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException("INVALID_CUSTOMER_TYPE", "Invalid customerType: " + raw);
        }
    }

    private CustomerType parseCustomerTypeOrDefault(String raw, CustomerType defaultType) {
        CustomerType parsed = parseCustomerType(raw);
        return parsed != null ? parsed : defaultType;
    }

    private CustomerStatus parseCustomerStatus(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return CustomerStatus.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException("INVALID_CUSTOMER_STATUS", "Invalid customer status: " + raw);
        }
    }

    private CustomerAddressType parseAddressType(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return CustomerAddressType.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException("INVALID_ADDRESS_TYPE", "Invalid customer address type: " + raw);
        }
    }

    private CustomerAddressType parseAddressTypeOrDefault(String raw, CustomerAddressType defaultType) {
        CustomerAddressType parsed = parseAddressType(raw);
        return parsed != null ? parsed : defaultType;
    }

    private CustomerRecordStatus parseRecordStatus(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return CustomerRecordStatus.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException("INVALID_STATUS", "Invalid status: " + raw);
        }
    }

    private Map<String, Object> snapshotCustomer(CustomerEntity entity) {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("customerType", entity.getCustomerType().name());
        snapshot.put("customerName", entity.getCustomerName());
        snapshot.put("status", entity.getStatus().name());
        return snapshot;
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

    private CustomerAddressView toAddressView(CustomerAddressEntity entity) {
        return new CustomerAddressView(
                entity.getId(),
                entity.getCompanyId(),
                entity.getCustomerId(),
                entity.getAddressType().name(),
                entity.getCountry(),
                entity.getRegion(),
                entity.getCity(),
                entity.getSubCity(),
                entity.getStreet(),
                entity.getAddressDescription(),
                entity.isDefault(),
                entity.getStatus().name(),
                entity.getCreatedAt(),
                entity.getUpdatedAt()
        );
    }

    private CustomerContactView toContactView(CustomerContactEntity entity) {
        return new CustomerContactView(
                entity.getId(),
                entity.getCompanyId(),
                entity.getCustomerId(),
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

    private CustomerSummary toSummary(CustomerEntity entity) {
        return new CustomerSummary(
                entity.getId(),
                entity.getCompanyId(),
                entity.getCustomerType().name(),
                entity.getCustomerName(),
                entity.getEmail(),
                entity.getPhoneNumber(),
                entity.getStatus().name()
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

