package com.company.inventory.notification.infrastructure;

import com.company.inventory.background.application.BackgroundJobRequest;
import com.company.inventory.background.application.BackgroundJobScheduler;
import com.company.inventory.background.application.OutboxEventMessage;
import com.company.inventory.background.application.OutboxEventHandler;
import com.company.inventory.customer.application.CustomerLookupPort;
import com.company.inventory.identity.application.NotificationRecipientPort;
import com.company.inventory.notification.application.NotificationOperations;
import com.company.inventory.notification.application.NotificationOperations.CreateNotificationCommand;
import com.company.inventory.notification.application.NotificationRoutingPolicy;
import com.company.inventory.notification.domain.NotificationChannel;
import com.company.inventory.notification.domain.NotificationRecipientType;
import com.company.inventory.notification.domain.NotificationTemplateEntity;
import com.company.inventory.notification.domain.NotificationTemplateSelector;
import com.company.inventory.notification.domain.TemplateRenderException;
import com.company.inventory.notification.domain.TemplateRenderer;
import com.company.inventory.order.application.OrderNotificationPort;
import com.company.inventory.tenant.application.CompanyManagementPort;
import com.company.inventory.tenant.application.CompanyView;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Translates committed business outbox events into notification records. The handler is idempotent:
 * deduplication keys are derived from aggregate, event, channel, and recipient so re-processing an
 * event never creates duplicate notifications or duplicate email jobs.
 */
@Component
class NotificationOutboxEventHandler implements OutboxEventHandler {

    private static final Logger log = LoggerFactory.getLogger(NotificationOutboxEventHandler.class);
    private static final TypeReference<Map<String, Object>> PAYLOAD_TYPE = new TypeReference<>() {
    };

    private final NotificationTemplateRepository templateRepository;
    private final NotificationOperations notificationOperations;
    private final NotificationRecipientPort recipientPort;
    private final CustomerLookupPort customerLookupPort;
    private final OrderNotificationPort orderNotificationPort;
    private final BackgroundJobScheduler backgroundJobScheduler;
    private final CompanyManagementPort companyManagementPort;
    private final ObjectMapper objectMapper;

    NotificationOutboxEventHandler(
            NotificationTemplateRepository templateRepository,
            NotificationOperations notificationOperations,
            NotificationRecipientPort recipientPort,
            CustomerLookupPort customerLookupPort,
            OrderNotificationPort orderNotificationPort,
            BackgroundJobScheduler backgroundJobScheduler,
            CompanyManagementPort companyManagementPort,
            ObjectMapper objectMapper
    ) {
        this.templateRepository = templateRepository;
        this.notificationOperations = notificationOperations;
        this.recipientPort = recipientPort;
        this.customerLookupPort = customerLookupPort;
        this.orderNotificationPort = orderNotificationPort;
        this.backgroundJobScheduler = backgroundJobScheduler;
        this.companyManagementPort = companyManagementPort;
        this.objectMapper = objectMapper;
    }

    @Override
    public boolean supports(String eventType) {
        return NotificationRoutingPolicy.internalPermissionFor(eventType) != null
                || NotificationRoutingPolicy.isCustomerFacing(eventType);
    }

    @Override
    public void handle(OutboxEventMessage event) {
        if (event.companyId() == null) {
            return;
        }
        Map<String, Object> payload = parsePayload(event.payload());
        String language = companyManagementPort.findCompany(event.companyId())
                .map(CompanyView::defaultLanguage)
                .orElse("en");
        List<NotificationTemplateEntity> templates = NotificationTemplateSelector.selectByChannel(
                templateRepository.findActiveForCompany(event.companyId(), event.eventType()),
                language
        );
        if (templates.isEmpty()) {
            log.debug("No active notification template for event type {}; skipping notifications",
                    event.eventType());
            return;
        }
        List<Target> targets = resolveTargets(event.companyId(), event.eventType(), payload);
        Instant now = Instant.now();
        for (Target target : targets) {
            for (NotificationTemplateEntity template : templates) {
                createForTarget(event, template, target, payload, now);
            }
        }
    }

    private void createForTarget(
            OutboxEventMessage event,
            NotificationTemplateEntity template,
            Target target,
            Map<String, Object> payload,
            Instant now
    ) {
        if (template.getChannel() == NotificationChannel.EMAIL
                && (target.address() == null || target.address().isBlank())) {
            log.debug("Skipping email notification for {} {} without an address",
                    target.type(), target.recipientId());
            return;
        }
        if (!notificationOperations.isEnabled(
                event.companyId(),
                target.type(),
                target.recipientId(),
                template.getNotificationType(),
                template.getChannel(),
                template.isMandatory())) {
            return;
        }
        Map<String, Object> variables = new HashMap<>(payload);
        variables.put("recipientName", target.displayName() == null ? "customer" : target.displayName());
        String subject;
        String body;
        try {
            subject = TemplateRenderer.renderSubject(template, variables);
            body = TemplateRenderer.render(template, variables);
        } catch (TemplateRenderException ex) {
            log.warn("Skipping notification for event {} type {}: {}",
                    event.id(), event.eventType(), ex.getMessage());
            return;
        }
        String deduplicationKey = event.aggregateType() + ":" + event.aggregateId() + ":"
                + event.eventType() + ":" + template.getChannel() + ":"
                + target.type() + ":" + target.recipientId();
        UUID notificationId = notificationOperations.create(new CreateNotificationCommand(
                event.companyId(),
                target.type(),
                target.recipientId(),
                target.membershipId(),
                target.address(),
                template.getChannel(),
                template.getNotificationType(),
                template.getTemplateCode(),
                subject,
                body,
                event.id(),
                deduplicationKey,
                event.aggregateType(),
                event.aggregateId()
        ));
        if (template.getChannel() == NotificationChannel.EMAIL) {
            backgroundJobScheduler.enqueue(new BackgroundJobRequest(
                    event.companyId(),
                    NotificationEmailJobHandler.JOB_TYPE,
                    Map.of("notificationId", notificationId),
                    0,
                    now,
                    "EMAIL_NOTIFICATION:" + notificationId,
                    null
            ));
        }
    }

    private List<Target> resolveTargets(UUID companyId, String eventType, Map<String, Object> payload) {
        Map<String, Target> targets = new LinkedHashMap<>();
        String permission = NotificationRoutingPolicy.internalPermissionFor(eventType);
        if (permission != null) {
            for (NotificationRecipientPort.Recipient recipient
                    : recipientPort.findActiveRecipientsByPermission(companyId, permission)) {
                addInternalTarget(targets, recipient);
            }
        }
        Object assignedMembershipId = payload.get("assignedPersonnelMembershipId");
        if (assignedMembershipId != null) {
            parseUuid(assignedMembershipId).flatMap(membershipId ->
                            recipientPort.findActiveRecipientByMembership(companyId, membershipId))
                    .ifPresent(recipient -> addInternalTarget(targets, recipient));
        }
        if (NotificationRoutingPolicy.isCustomerFacing(eventType)) {
            UUID customerId = resolveCustomerId(companyId, payload);
            if (customerId != null) {
                customerLookupPort.findCustomer(companyId, customerId).ifPresent(customer ->
                        targets.putIfAbsent("CUSTOMER:" + customer.customerId(), new Target(
                                NotificationRecipientType.CUSTOMER,
                                customer.customerId(),
                                null,
                                customer.email(),
                                customer.customerName()
                        )));
            }
        }
        return new ArrayList<>(targets.values());
    }

    private UUID resolveCustomerId(UUID companyId, Map<String, Object> payload) {
        UUID direct = parseUuid(payload.get("customerId")).orElse(null);
        if (direct != null) {
            return direct;
        }
        UUID salesOrderId = parseUuid(payload.get("salesOrderId")).orElse(null);
        if (salesOrderId == null) {
            return null;
        }
        return orderNotificationPort.findCustomerId(companyId, salesOrderId).orElse(null);
    }

    private void addInternalTarget(Map<String, Target> targets, NotificationRecipientPort.Recipient recipient) {
        targets.putIfAbsent("INTERNAL_USER:" + recipient.userId(), new Target(
                NotificationRecipientType.INTERNAL_USER,
                recipient.userId(),
                recipient.membershipId(),
                recipient.email(),
                recipient.fullName()
        ));
    }

    private Map<String, Object> parsePayload(String payload) {
        if (payload == null || payload.isBlank()) {
            return Map.of();
        }
        try {
            return objectMapper.readValue(payload, PAYLOAD_TYPE);
        } catch (RuntimeException ex) {
            log.warn("Outbox event payload could not be parsed: {}", ex.getMessage());
            return Map.of();
        }
    }

    private java.util.Optional<UUID> parseUuid(Object value) {
        if (value == null) {
            return java.util.Optional.empty();
        }
        try {
            return java.util.Optional.of(UUID.fromString(String.valueOf(value)));
        } catch (IllegalArgumentException ex) {
            return java.util.Optional.empty();
        }
    }

    private record Target(
            NotificationRecipientType type,
            UUID recipientId,
            UUID membershipId,
            String address,
            String displayName
    ) {
    }
}
