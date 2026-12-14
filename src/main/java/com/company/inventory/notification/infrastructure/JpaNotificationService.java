package com.company.inventory.notification.infrastructure;

import com.company.inventory.common.api.PageableFactory;
import com.company.inventory.common.api.PagedResponse;
import com.company.inventory.common.application.security.AuthenticatedPrincipal;
import com.company.inventory.common.config.AppProperties;
import com.company.inventory.common.exception.BadRequestException;
import com.company.inventory.common.exception.BusinessRuleException;
import com.company.inventory.common.exception.ResourceNotFoundException;
import com.company.inventory.customer.application.CustomerLookupPort;
import com.company.inventory.notification.application.NotificationService;
import com.company.inventory.notification.domain.NotificationChannel;
import com.company.inventory.notification.domain.NotificationDeliveryEntity;
import com.company.inventory.notification.domain.NotificationDeliveryStatus;
import com.company.inventory.notification.domain.NotificationEntity;
import com.company.inventory.notification.domain.NotificationPreferenceEntity;
import com.company.inventory.notification.domain.NotificationRecipientType;
import com.company.inventory.notification.domain.NotificationStatus;
import com.company.inventory.notification.domain.NotificationTemplateEntity;
import com.company.inventory.notification.domain.NotificationTemplateSelector;
import com.company.inventory.tenant.application.CompanyManagementPort;
import com.company.inventory.tenant.application.CompanyView;
import com.company.inventory.tenant.application.TenantContextPort;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Notification inbox, preference, and administrative monitoring service. Internal users only see
 * their own notifications; portal customers only see notifications for customers linked to their
 * active portal account.
 */
@Service
class JpaNotificationService implements NotificationService {

    private static final Map<String, String> INBOX_SORT_FIELDS = new LinkedHashMap<>();
    private static final Map<String, String> ADMIN_SORT_FIELDS = new LinkedHashMap<>();

    static {
        INBOX_SORT_FIELDS.put("createdAt", "createdAt");
        INBOX_SORT_FIELDS.put("status", "status");
        INBOX_SORT_FIELDS.put("notificationType", "notificationType");
        INBOX_SORT_FIELDS.put("channel", "channel");
        INBOX_SORT_FIELDS.put("readAt", "readAt");
        ADMIN_SORT_FIELDS.putAll(INBOX_SORT_FIELDS);
        ADMIN_SORT_FIELDS.put("recipientType", "recipientType");
        ADMIN_SORT_FIELDS.put("sentAt", "sentAt");
        ADMIN_SORT_FIELDS.put("deliveredAt", "deliveredAt");
    }

    private final NotificationRepository notificationRepository;
    private final NotificationPreferenceRepository preferenceRepository;
    private final NotificationDeliveryRepository deliveryRepository;
    private final NotificationTemplateRepository templateRepository;
    private final CustomerLookupPort customerLookupPort;
    private final CompanyManagementPort companyManagementPort;
    private final TenantContextPort tenantContextPort;
    private final AppProperties appProperties;

    JpaNotificationService(
            NotificationRepository notificationRepository,
            NotificationPreferenceRepository preferenceRepository,
            NotificationDeliveryRepository deliveryRepository,
            NotificationTemplateRepository templateRepository,
            CustomerLookupPort customerLookupPort,
            CompanyManagementPort companyManagementPort,
            TenantContextPort tenantContextPort,
            AppProperties appProperties
    ) {
        this.notificationRepository = notificationRepository;
        this.preferenceRepository = preferenceRepository;
        this.deliveryRepository = deliveryRepository;
        this.templateRepository = templateRepository;
        this.customerLookupPort = customerLookupPort;
        this.companyManagementPort = companyManagementPort;
        this.tenantContextPort = tenantContextPort;
        this.appProperties = appProperties;
    }

    @Override
    @Transactional(readOnly = true)
    public PagedResponse<NotificationView> listMine(
            AuthenticatedPrincipal principal,
            String status,
            String channel,
            Boolean unreadOnly,
            Integer page,
            Integer size,
            String sort
    ) {
        RecipientScope scope = requireScope(principal);
        if (scope.recipientIds().isEmpty()) {
            return emptyPage(page, size);
        }
        NotificationStatus parsedStatus = parseStatus(status);
        NotificationChannel parsedChannel = parseChannel(channel);
        boolean unread = Boolean.TRUE.equals(unreadOnly);
        Pageable pageable = PageableFactory.build(
                page,
                size,
                sort,
                appProperties.pagination().defaultSize(),
                appProperties.pagination().maxSize(),
                INBOX_SORT_FIELDS,
                Sort.by(Sort.Direction.DESC, "createdAt")
        );
        tenantContextPort.applyTransactionTenantContext(scope.companyId());
        Specification<NotificationEntity> specification = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("companyId"), scope.companyId()));
            predicates.add(cb.equal(root.get("recipientType"), scope.recipientType()));
            predicates.add(root.get("recipientId").in(scope.recipientIds()));
            if (parsedStatus != null) {
                predicates.add(cb.equal(root.get("status"), parsedStatus));
            }
            if (parsedChannel != null) {
                predicates.add(cb.equal(root.get("channel"), parsedChannel));
            }
            if (unread) {
                predicates.add(cb.notEqual(root.get("status"), NotificationStatus.READ));
                predicates.add(cb.notEqual(root.get("status"), NotificationStatus.CANCELLED));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };
        Page<NotificationView> result = notificationRepository.findAll(specification, pageable)
                .map(this::toView);
        return PagedResponse.from(result);
    }

    @Override
    @Transactional(readOnly = true)
    public NotificationView getMine(AuthenticatedPrincipal principal, UUID notificationId) {
        RecipientScope scope = requireScope(principal);
        NotificationEntity notification = findOwned(scope, notificationId);
        return toView(notification);
    }

    @Override
    @Transactional
    public NotificationView markRead(AuthenticatedPrincipal principal, UUID notificationId) {
        RecipientScope scope = requireScope(principal);
        NotificationEntity notification = findOwned(scope, notificationId);
        notification.read(Instant.now());
        notificationRepository.save(notification);
        return toView(notification);
    }

    @Override
    @Transactional
    public int markAllRead(AuthenticatedPrincipal principal) {
        RecipientScope scope = requireScope(principal);
        if (scope.recipientIds().isEmpty()) {
            return 0;
        }
        tenantContextPort.applyTransactionTenantContext(scope.companyId());
        Instant now = Instant.now();
        int updated = 0;
        for (UUID recipientId : scope.recipientIds()) {
            updated += notificationRepository.markAllRead(
                    scope.companyId(), scope.recipientType(), recipientId, now);
        }
        return updated;
    }

    @Override
    @Transactional(readOnly = true)
    public NotificationPreferencesView getPreferences(AuthenticatedPrincipal principal) {
        RecipientScope scope = requireScope(principal);
        if (scope.companyId() == null || scope.recipientIds().isEmpty()) {
            return new NotificationPreferencesView(List.of());
        }
        UUID recipientId = scope.recipientIds().getFirst();
        tenantContextPort.applyTransactionTenantContext(scope.companyId());
        List<NotificationTemplateEntity> templates = effectiveTemplates(scope.companyId());
        List<NotificationPreferenceEntity> explicit = recipientId == null
                ? List.of()
                : preferenceRepository.findAllByCompanyIdAndRecipientTypeAndRecipientId(
                        scope.companyId(), scope.recipientType(), recipientId);
        Map<String, NotificationPreferenceEntity> byKey = new LinkedHashMap<>();
        for (NotificationPreferenceEntity preference : explicit) {
            byKey.put(preferenceKey(preference.getNotificationType(), preference.getChannel()), preference);
        }
        List<PreferenceItem> items = new ArrayList<>();
        for (NotificationTemplateEntity template : templates) {
            NotificationPreferenceEntity preference = byKey.get(
                    preferenceKey(template.getNotificationType(), template.getChannel()));
            boolean enabled = template.isMandatory()
                    || preference == null
                    || preference.isEnabled();
            items.add(new PreferenceItem(
                    template.getNotificationType(),
                    template.getChannel().name(),
                    enabled,
                    template.isMandatory()
            ));
        }
        return new NotificationPreferencesView(List.copyOf(items));
    }

    @Override
    @Transactional
    public NotificationPreferencesView updatePreferences(
            AuthenticatedPrincipal principal,
            List<PreferenceUpdate> updates
    ) {
        RecipientScope scope = requireScope(principal);
        if (scope.recipientIds().isEmpty()) {
            throw new BadRequestException("NO_LINKED_CUSTOMER", "No active customer link is available");
        }
        tenantContextPort.applyTransactionTenantContext(scope.companyId());
        UUID recipientId = scope.recipientIds().getFirst();
        List<NotificationTemplateEntity> templates = effectiveTemplates(scope.companyId());
        Map<String, NotificationTemplateEntity> templateByKey = new LinkedHashMap<>();
        for (NotificationTemplateEntity template : templates) {
            templateByKey.put(preferenceKey(template.getNotificationType(), template.getChannel()), template);
        }
        for (PreferenceUpdate update : updates) {
            String key = preferenceKey(update.notificationType(), parseChannel(update.channel()));
            NotificationTemplateEntity template = templateByKey.get(key);
            if (template == null) {
                throw new BadRequestException(
                        "UNKNOWN_NOTIFICATION_TYPE",
                        "No notification template exists for type " + update.notificationType()
                                + " and channel " + update.channel()
                );
            }
            if (template.isMandatory() && !update.enabled()) {
                throw new BusinessRuleException(
                        "MANDATORY_NOTIFICATION_REQUIRED",
                        "Mandatory notifications cannot be disabled: " + update.notificationType()
                );
            }
            NotificationChannel channel = template.getChannel();
            NotificationPreferenceEntity preference = preferenceRepository
                    .findByCompanyIdAndRecipientTypeAndRecipientIdAndNotificationTypeAndChannel(
                            scope.companyId(),
                            scope.recipientType(),
                            recipientId,
                            template.getNotificationType(),
                            channel
                    )
                    .orElseGet(() -> new NotificationPreferenceEntity(
                            scope.companyId(),
                            scope.recipientType(),
                            recipientId,
                            template.getNotificationType(),
                            channel,
                            update.enabled()
                    ));
            preference.setEnabled(update.enabled());
            preferenceRepository.save(preference);
        }
        return getPreferences(principal);
    }

    @Override
    @Transactional(readOnly = true)
    public PagedResponse<AdminNotificationView> listCompanyNotifications(
            AuthenticatedPrincipal principal,
            String status,
            String channel,
            String recipientType,
            Integer page,
            Integer size,
            String sort
    ) {
        if (principal == null || principal.activeCompanyId() == null) {
            throw new BadRequestException("COMPANY_CONTEXT_REQUIRED", "An active company context is required");
        }
        UUID companyId = principal.activeCompanyId();
        tenantContextPort.applyTransactionTenantContext(companyId);
        NotificationStatus parsedStatus = parseStatus(status);
        NotificationChannel parsedChannel = parseChannel(channel);
        NotificationRecipientType parsedRecipientType = parseRecipientType(recipientType);
        Pageable pageable = PageableFactory.build(
                page,
                size,
                sort,
                appProperties.pagination().defaultSize(),
                appProperties.pagination().maxSize(),
                ADMIN_SORT_FIELDS,
                Sort.by(Sort.Direction.DESC, "createdAt")
        );
        Specification<NotificationEntity> specification = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("companyId"), companyId));
            if (parsedStatus != null) {
                predicates.add(cb.equal(root.get("status"), parsedStatus));
            }
            if (parsedChannel != null) {
                predicates.add(cb.equal(root.get("channel"), parsedChannel));
            }
            if (parsedRecipientType != null) {
                predicates.add(cb.equal(root.get("recipientType"), parsedRecipientType));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };
        Page<AdminNotificationView> result = notificationRepository.findAll(specification, pageable)
                .map(this::toAdminView);
        return PagedResponse.from(result);
    }

    @Override
    @Transactional(readOnly = true)
    public AdminNotificationSummaryView getCompanyNotificationSummary(AuthenticatedPrincipal principal) {
        if (principal == null || principal.activeCompanyId() == null) {
            throw new BadRequestException("COMPANY_CONTEXT_REQUIRED", "An active company context is required");
        }
        UUID companyId = principal.activeCompanyId();
        tenantContextPort.applyTransactionTenantContext(companyId);
        Instant since = Instant.now().minusSeconds(900);
        return new AdminNotificationSummaryView(
                companyId,
                notificationRepository.countByCompanyIdAndStatus(companyId, NotificationStatus.PENDING),
                notificationRepository.countByCompanyIdAndStatus(companyId, NotificationStatus.PROCESSING),
                notificationRepository.countByCompanyIdAndStatus(companyId, NotificationStatus.SENT),
                notificationRepository.countByCompanyIdAndStatus(companyId, NotificationStatus.DELIVERED),
                notificationRepository.countByCompanyIdAndStatus(companyId, NotificationStatus.READ),
                notificationRepository.countByCompanyIdAndStatus(companyId, NotificationStatus.FAILED),
                notificationRepository.countByCompanyIdAndStatus(companyId, NotificationStatus.CANCELLED),
                deliveryRepository.countByCompanyId(companyId),
                deliveryRepository.countByCompanyIdAndStatusAndAttemptedAtAfter(
                        companyId, NotificationDeliveryStatus.FAILED, since)
        );
    }

    private NotificationEntity findOwned(RecipientScope scope, UUID notificationId) {
        if (scope.companyId() == null) {
            throw new ResourceNotFoundException("Notification", notificationId);
        }
        tenantContextPort.applyTransactionTenantContext(scope.companyId());
        NotificationEntity notification = notificationRepository
                .findByIdAndCompanyId(notificationId, scope.companyId())
                .orElseThrow(() -> new ResourceNotFoundException("Notification", notificationId));
        if (notification.getRecipientType() != scope.recipientType()
                || !scope.recipientIds().contains(notification.getRecipientId())) {
            throw new ResourceNotFoundException("Notification", notificationId);
        }
        return notification;
    }

    private NotificationView toView(NotificationEntity notification) {
        return new NotificationView(
                notification.getId(),
                notification.getNotificationType(),
                notification.getChannel().name(),
                notification.getSubject(),
                notification.getBody(),
                notification.getStatus().name(),
                notification.getReadAt(),
                notification.getCreatedAt(),
                notification.getRelatedEntityType(),
                notification.getRelatedEntityId()
        );
    }

    private AdminNotificationView toAdminView(NotificationEntity notification) {
        List<NotificationDeliveryEntity> deliveries = deliveryRepository
                .findAllByCompanyIdAndNotificationIdOrderByAttemptNumberAsc(
                        notification.getCompanyId(), notification.getId());
        String lastError = deliveries.isEmpty() ? null : deliveries.getLast().getErrorMessage();
        return new AdminNotificationView(
                notification.getId(),
                notification.getCompanyId(),
                notification.getRecipientType().name(),
                notification.getRecipientId(),
                notification.getRecipientMembershipId(),
                notification.getChannel().name(),
                notification.getNotificationType(),
                notification.getSubject(),
                notification.getStatus().name(),
                notification.getSentAt(),
                notification.getDeliveredAt(),
                notification.getReadAt(),
                notification.getCreatedAt(),
                deliveries.size(),
                lastError
        );
    }

    private List<NotificationTemplateEntity> effectiveTemplates(UUID companyId) {
        String language = companyManagementPort.findCompany(companyId)
                .map(CompanyView::defaultLanguage)
                .orElse("en");
        return NotificationTemplateSelector.selectEffectiveForCompany(
                templateRepository.findAllByActiveTrueOrderByNotificationTypeAscChannelAsc(),
                companyId,
                language
        );
    }

    private RecipientScope requireScope(AuthenticatedPrincipal principal) {
        if (principal == null) {
            throw new BadRequestException("AUTHENTICATION_REQUIRED", "An authenticated principal is required");
        }
        if ("CUSTOMER_PORTAL".equals(principal.actorType())) {
            List<UUID> linkedCustomerIds = customerLookupPort.findLinkedCustomerIds(principal.principalId());
            if (linkedCustomerIds == null || linkedCustomerIds.isEmpty()) {
                return new RecipientScope(null, NotificationRecipientType.CUSTOMER, List.of());
            }
            CustomerLookupPort.CustomerPortalLinkSummary link = customerLookupPort
                    .requireActivePortalCustomerLink(principal.principalId(), linkedCustomerIds.getFirst());
            return new RecipientScope(
                    link.companyId(),
                    NotificationRecipientType.CUSTOMER,
                    List.copyOf(new LinkedHashSet<>(linkedCustomerIds))
            );
        }
        if (principal.activeCompanyId() == null) {
            throw new BadRequestException("COMPANY_CONTEXT_REQUIRED", "An active company context is required");
        }
        return new RecipientScope(
                principal.activeCompanyId(),
                NotificationRecipientType.INTERNAL_USER,
                List.of(principal.principalId())
        );
    }

    private PagedResponse<NotificationView> emptyPage(Integer page, Integer size) {
        return new PagedResponse<>(
                List.of(),
                page == null ? 0 : Math.max(0, page),
                size == null ? appProperties.pagination().defaultSize() : size,
                0,
                0
        );
    }

    private NotificationStatus parseStatus(String status) {
        String value = trimToNull(status);
        if (value == null) {
            return null;
        }
        try {
            return NotificationStatus.valueOf(value.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException("INVALID_NOTIFICATION_STATUS", "Unknown notification status: " + status);
        }
    }

    private NotificationChannel parseChannel(String channel) {
        String value = trimToNull(channel);
        if (value == null) {
            return null;
        }
        try {
            return NotificationChannel.valueOf(value.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException("INVALID_NOTIFICATION_CHANNEL", "Unknown notification channel: " + channel);
        }
    }

    private NotificationRecipientType parseRecipientType(String recipientType) {
        String value = trimToNull(recipientType);
        if (value == null) {
            return null;
        }
        try {
            return NotificationRecipientType.valueOf(value.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException("INVALID_RECIPIENT_TYPE", "Unknown recipient type: " + recipientType);
        }
    }

    private static String preferenceKey(String notificationType, NotificationChannel channel) {
        return notificationType + "|" + channel.name();
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private record RecipientScope(
            UUID companyId,
            NotificationRecipientType recipientType,
            List<UUID> recipientIds
    ) {
        RecipientScope {
            recipientIds = recipientIds == null ? List.of() : List.copyOf(recipientIds);
        }
    }
}
