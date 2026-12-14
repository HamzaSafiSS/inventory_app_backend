package com.company.inventory.delivery.infrastructure;

import com.company.inventory.audit.application.AuditEventPublisher;
import com.company.inventory.audit.application.AuditEventRequest;
import com.company.inventory.background.application.OutboxEventPublisher;
import com.company.inventory.background.application.OutboxEventRequest;
import com.company.inventory.common.api.PagedResponse;
import com.company.inventory.common.application.security.AuthenticatedPrincipal;
import com.company.inventory.common.exception.BusinessRuleException;
import com.company.inventory.common.exception.ConflictException;
import com.company.inventory.common.exception.ResourceNotFoundException;
import com.company.inventory.customer.application.CustomerLookupPort;
import com.company.inventory.customer.application.CustomerLookupPort.CustomerSummary;
import com.company.inventory.delivery.application.DeliveryService;
import com.company.inventory.delivery.domain.AssignmentStatus;
import com.company.inventory.delivery.domain.AttemptStatus;
import com.company.inventory.delivery.domain.DeliveryAssignmentEntity;
import com.company.inventory.delivery.domain.DeliveryAttemptEntity;
import com.company.inventory.delivery.domain.DeliveryEntity;
import com.company.inventory.delivery.domain.DeliveryStatus;
import com.company.inventory.delivery.domain.DeliveryStatusHistoryEntity;
import com.company.inventory.delivery.domain.ProofOfDeliveryEntity;
import com.company.inventory.fulfillment.application.FulfillmentDeliveryPort;
import com.company.inventory.fulfillment.application.FulfillmentDeliveryPort.DispatchedItemView;
import com.company.inventory.fulfillment.application.FulfillmentDeliveryPort.FulfillmentDispatchView;
import com.company.inventory.order.application.OrderDeliveryPort;
import com.company.inventory.order.application.OrderDeliveryPort.OrderForDeliveryView;
import com.company.inventory.tenant.application.CompanyManagementPort;
import com.company.inventory.tenant.application.CompanyMembershipView;
import com.company.inventory.tenant.application.MembershipService;
import com.company.inventory.tenant.application.SystemRoleCodes;
import com.company.inventory.tenant.application.TenantContextPort;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
class JpaDeliveryService implements DeliveryService {

    private static final Set<DeliveryStatus> TERMINAL_NON_ACTIVE_DELIVERY_STATUSES = Set.of(
            DeliveryStatus.FAILED,
            DeliveryStatus.RETURNED_TO_SENDER
    );

    private final DeliveryRepository deliveryRepository;
    private final DeliveryAssignmentRepository assignmentRepository;
    private final DeliveryAttemptRepository attemptRepository;
    private final ProofOfDeliveryRepository podRepository;
    private final DeliveryStatusHistoryRepository historyRepository;
    private final DeliverySupportHelper helper;
    private final CompanyManagementPort companyManagementPort;
    private final MembershipService membershipService;
    private final FulfillmentDeliveryPort fulfillmentDeliveryPort;
    private final OrderDeliveryPort orderDeliveryPort;
    private final CustomerLookupPort customerLookupPort;
    private final TenantContextPort tenantContextPort;
    private final OutboxEventPublisher outboxEventPublisher;
    private final AuditEventPublisher auditEventPublisher;

    JpaDeliveryService(
            DeliveryRepository deliveryRepository,
            DeliveryAssignmentRepository assignmentRepository,
            DeliveryAttemptRepository attemptRepository,
            ProofOfDeliveryRepository podRepository,
            DeliveryStatusHistoryRepository historyRepository,
            DeliverySupportHelper helper,
            CompanyManagementPort companyManagementPort,
            MembershipService membershipService,
            FulfillmentDeliveryPort fulfillmentDeliveryPort,
            OrderDeliveryPort orderDeliveryPort,
            CustomerLookupPort customerLookupPort,
            TenantContextPort tenantContextPort,
            OutboxEventPublisher outboxEventPublisher,
            AuditEventPublisher auditEventPublisher
    ) {
        this.deliveryRepository = deliveryRepository;
        this.assignmentRepository = assignmentRepository;
        this.attemptRepository = attemptRepository;
        this.podRepository = podRepository;
        this.historyRepository = historyRepository;
        this.helper = helper;
        this.companyManagementPort = companyManagementPort;
        this.membershipService = membershipService;
        this.fulfillmentDeliveryPort = fulfillmentDeliveryPort;
        this.orderDeliveryPort = orderDeliveryPort;
        this.customerLookupPort = customerLookupPort;
        this.tenantContextPort = tenantContextPort;
        this.outboxEventPublisher = outboxEventPublisher;
        this.auditEventPublisher = auditEventPublisher;
    }

    @Override
    @Transactional(readOnly = true)
    public PagedResponse<DeliveryView> listDeliveries(
            AuthenticatedPrincipal principal,
            UUID salesOrderId,
            UUID fulfillmentId,
            UUID warehouseId,
            UUID assignedPersonnelMembershipId,
            String status,
            String search,
            Pageable pageable
    ) {
        UUID companyId = helper.requireCompanyId(principal);
        tenantContextPort.applyTransactionTenantContext(companyId);

        boolean assignedOnly = helper.isAssignedDeliveryPersonnelOnly(principal);
        if (!assignedOnly) {
            helper.enforceWarehouseAccess(principal, warehouseId);
            if (!principal.companyWideLocationAccess() && principal.allowedWarehouseIds().isEmpty()) {
                return PagedResponse.from(Page.empty(pageable));
            }
        } else if (principal.membershipId() == null) {
            return PagedResponse.from(Page.empty(pageable));
        }

        DeliveryStatus parsedStatus = helper.parseDeliveryStatus(status);
        String q = helper.trimToNull(search);

        Specification<DeliveryEntity> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("companyId"), companyId));
            if (salesOrderId != null) {
                predicates.add(cb.equal(root.get("salesOrderId"), salesOrderId));
            }
            if (fulfillmentId != null) {
                predicates.add(cb.equal(root.get("fulfillmentId"), fulfillmentId));
            }
            if (assignedOnly) {
                predicates.add(cb.equal(root.get("assignedPersonnelMembershipId"), principal.membershipId()));
            } else {
                if (assignedPersonnelMembershipId != null) {
                    predicates.add(cb.equal(root.get("assignedPersonnelMembershipId"), assignedPersonnelMembershipId));
                }
                if (warehouseId != null) {
                    predicates.add(cb.equal(root.get("warehouseId"), warehouseId));
                } else if (!principal.companyWideLocationAccess()) {
                    predicates.add(root.get("warehouseId").in(principal.allowedWarehouseIds()));
                }
            }
            if (parsedStatus != null) {
                predicates.add(cb.equal(root.get("deliveryStatus"), parsedStatus));
            }
            if (q != null) {
                String pattern = "%" + q.toLowerCase(Locale.ROOT) + "%";
                predicates.add(cb.or(
                        cb.like(cb.lower(root.get("deliveryNumber")), pattern),
                        cb.like(cb.lower(root.get("trackingNumber")), pattern),
                        cb.like(cb.lower(root.get("customerNameSnapshot")), pattern)
                ));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };

        Page<DeliveryEntity> page = deliveryRepository.findAll(spec, pageable);
        Map<UUID, String> orderNumberCache = new LinkedHashMap<>();
        Map<UUID, String> fulfillmentNumberCache = new LinkedHashMap<>();

        Page<DeliveryView> mapped = page.map(d -> {
            String orderNumber = orderNumberCache.computeIfAbsent(
                    d.getSalesOrderId(),
                    id -> orderDeliveryPort.requireOrderForDelivery(companyId, id).orderNumber()
            );
            String fulfillmentNumber = fulfillmentNumberCache.computeIfAbsent(
                    d.getFulfillmentId(),
                    id -> fulfillmentDeliveryPort.requireDispatchedFulfillment(companyId, id).fulfillmentNumber()
            );
            return helper.toView(d, orderNumber, fulfillmentNumber);
        });
        return PagedResponse.from(mapped);
    }

    @Override
    @Transactional(readOnly = true)
    public DeliveryDetailView getDelivery(AuthenticatedPrincipal principal, UUID deliveryId) {
        UUID companyId = helper.requireCompanyId(principal);
        tenantContextPort.applyTransactionTenantContext(companyId);

        DeliveryEntity delivery = deliveryRepository.findByIdAndCompanyId(deliveryId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Delivery", deliveryId));
        helper.enforceReadAccess(principal, delivery);

        return loadDetail(companyId, delivery);
    }

    @Override
    @Transactional
    public DeliveryDetailView createDelivery(
            AuthenticatedPrincipal principal,
            CreateDeliveryCommand command,
            String ipAddress
    ) {
        UUID companyId = helper.requireCompanyId(principal);
        companyManagementPort.requireActiveCompany(companyId);
        tenantContextPort.applyTransactionTenantContext(companyId);

        FulfillmentDispatchView fulfillment = fulfillmentDeliveryPort.requireDispatchedFulfillment(
                companyId, command.fulfillmentId()
        );
        if (command.salesOrderId() != null && !command.salesOrderId().equals(fulfillment.salesOrderId())) {
            throw new BusinessRuleException(
                    "FULFILLMENT_ORDER_MISMATCH",
                    "Fulfillment " + fulfillment.fulfillmentNumber() + " does not belong to order " + command.salesOrderId()
            );
        }

        if (deliveryRepository.existsByCompanyIdAndFulfillmentIdAndDeliveryStatusNotIn(
                companyId, fulfillment.fulfillmentId(), TERMINAL_NON_ACTIVE_DELIVERY_STATUSES
        )) {
            throw new ConflictException(
                    "DUPLICATE_DELIVERY_FOR_FULFILLMENT",
                    "An active or completed delivery already exists for fulfillment " + fulfillment.fulfillmentNumber()
            );
        }

        OrderForDeliveryView order = orderDeliveryPort.requireOrderForDelivery(companyId, fulfillment.salesOrderId());
        String phoneSnapshot = customerLookupPort.findCustomer(companyId, order.customerId())
                .map(CustomerSummary::phoneNumber)
                .orElse(null);

        String deliveryNumber = helper.trimToNull(command.deliveryNumber());
        if (deliveryNumber == null) {
            deliveryNumber = helper.generateNumber("DLV");
        } else if (deliveryRepository.existsByCompanyIdAndDeliveryNumberIgnoreCase(companyId, deliveryNumber)) {
            throw new ConflictException("DUPLICATE_DELIVERY_NUMBER", "Delivery number already exists: " + deliveryNumber);
        }

        String trackingNumber = helper.trimToNull(command.trackingNumber());
        if (trackingNumber == null) {
            trackingNumber = helper.generateNumber("TRK");
        } else if (deliveryRepository.existsByCompanyIdAndTrackingNumberIgnoreCase(companyId, trackingNumber)) {
            throw new ConflictException("DUPLICATE_TRACKING_NUMBER", "Tracking number already exists: " + trackingNumber);
        }

        String addressSnapshot = helper.trimToNull(command.deliveryAddressSnapshot());
        if (addressSnapshot == null) {
            addressSnapshot = order.deliveryAddressSnapshot();
        }

        if (command.deliveryPersonnelMembershipId() != null) {
            verifyEligibleDeliveryPersonnel(companyId, command.deliveryPersonnelMembershipId());
        }

        Instant now = Instant.now();
        DeliveryEntity delivery = deliveryRepository.save(new DeliveryEntity(
                companyId,
                deliveryNumber,
                trackingNumber,
                order.orderId(),
                fulfillment.fulfillmentId(),
                fulfillment.warehouseId(),
                order.customerId(),
                order.customerNameSnapshot(),
                phoneSnapshot,
                addressSnapshot,
                command.scheduledAt(),
                helper.trimToNull(command.notes()),
                principal.principalId()
        ));

        helper.recordStatusHistory(
                companyId,
                delivery.getId(),
                null,
                DeliveryStatus.PENDING,
                "Shipment created from dispatched fulfillment " + fulfillment.fulfillmentNumber(),
                helper.trimToNull(command.notes()),
                principal.principalId(),
                principal.actorType(),
                null,
                now
        );

        if (command.deliveryPersonnelMembershipId() != null) {
            applyAssignmentInternal(
                    companyId,
                    delivery,
                    command.deliveryPersonnelMembershipId(),
                    command.scheduledAt(),
                    "Assigned on creation",
                    principal,
                    now
            );
            delivery = deliveryRepository.save(delivery);
        }

        outboxEventPublisher.publish(new OutboxEventRequest(
                companyId,
                "Delivery",
                delivery.getId(),
                "DELIVERY_CREATED",
                Map.of(
                        "deliveryId", delivery.getId(),
                        "deliveryNumber", delivery.getDeliveryNumber(),
                        "trackingNumber", delivery.getTrackingNumber(),
                        "salesOrderId", order.orderId(),
                        "fulfillmentId", fulfillment.fulfillmentId()
                )
        ));
        auditEventPublisher.record(AuditEventRequest.success(
                companyId,
                principal.principalId(),
                principal.actorType(),
                "DELIVERY_CREATED",
                "Delivery",
                delivery.getId(),
                null,
                Map.of(
                        "deliveryNumber", delivery.getDeliveryNumber(),
                        "trackingNumber", delivery.getTrackingNumber(),
                        "salesOrderId", order.orderId(),
                        "fulfillmentId", fulfillment.fulfillmentId()
                ),
                ipAddress
        ));

        return loadDetail(companyId, delivery);
    }

    @Override
    @Transactional
    public DeliveryDetailView assignDelivery(
            AuthenticatedPrincipal principal,
            UUID deliveryId,
            AssignDeliveryCommand command,
            String ipAddress
    ) {
        UUID companyId = helper.requireCompanyId(principal);
        companyManagementPort.requireActiveCompany(companyId);
        tenantContextPort.applyTransactionTenantContext(companyId);

        DeliveryEntity delivery = deliveryRepository.findByIdAndCompanyIdForUpdate(deliveryId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Delivery", deliveryId));
        verifyEligibleDeliveryPersonnel(companyId, command.deliveryPersonnelMembershipId());

        Instant now = Instant.now();
        applyAssignmentInternal(
                companyId,
                delivery,
                command.deliveryPersonnelMembershipId(),
                command.scheduledAt(),
                helper.trimToNull(command.notes()),
                principal,
                now
        );
        deliveryRepository.save(delivery);

        outboxEventPublisher.publish(new OutboxEventRequest(
                companyId,
                "Delivery",
                delivery.getId(),
                "DELIVERY_ASSIGNED",
                Map.of(
                        "deliveryId", delivery.getId(),
                        "deliveryNumber", delivery.getDeliveryNumber(),
                        "assignedPersonnelMembershipId", command.deliveryPersonnelMembershipId()
                )
        ));
        auditEventPublisher.record(AuditEventRequest.success(
                companyId,
                principal.principalId(),
                principal.actorType(),
                "DELIVERY_ASSIGNED",
                "Delivery",
                delivery.getId(),
                null,
                Map.of("assignedPersonnelMembershipId", command.deliveryPersonnelMembershipId()),
                ipAddress
        ));

        return loadDetail(companyId, delivery);
    }

    @Override
    @Transactional
    public DeliveryDetailView startDelivery(
            AuthenticatedPrincipal principal,
            UUID deliveryId,
            StartDeliveryCommand command,
            String ipAddress
    ) {
        UUID companyId = helper.requireCompanyId(principal);
        companyManagementPort.requireActiveCompany(companyId);
        tenantContextPort.applyTransactionTenantContext(companyId);

        DeliveryEntity delivery = deliveryRepository.findByIdAndCompanyIdForUpdate(deliveryId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Delivery", deliveryId));
        helper.enforceMutationAccess(principal, delivery);

        DeliveryStatus targetStage = command != null && helper.trimToNull(command.targetStatus()) != null
                ? helper.parseDeliveryStatus(command.targetStatus())
                : DeliveryStatus.IN_TRANSIT;
        String notes = command != null ? helper.trimToNull(command.notes()) : null;

        Instant now = Instant.now();
        DeliveryStatus previous = delivery.startTransit(targetStage, now, notes);
        deliveryRepository.save(delivery);

        helper.recordStatusHistory(
                companyId,
                delivery.getId(),
                previous,
                delivery.getDeliveryStatus(),
                "Delivery status updated to " + delivery.getDeliveryStatus(),
                notes,
                principal.principalId(),
                principal.actorType(),
                delivery.getAssignedPersonnelMembershipId(),
                now
        );
        outboxEventPublisher.publish(new OutboxEventRequest(
                companyId, "Delivery", delivery.getId(), "DELIVERY_STARTED",
                Map.of("deliveryId", delivery.getId(),
                        "deliveryNumber", delivery.getDeliveryNumber(),
                        "status", delivery.getDeliveryStatus().name(),
                        "salesOrderId", delivery.getSalesOrderId())
        ));
        auditEventPublisher.record(AuditEventRequest.success(
                companyId, principal.principalId(), principal.actorType(),
                "DELIVERY_STARTED", "Delivery", delivery.getId(),
                null, Map.of("status", delivery.getDeliveryStatus().name()), ipAddress
        ));

        return loadDetail(companyId, delivery);
    }

    @Override
    @Transactional
    public DeliveryDetailView recordAttempt(
            AuthenticatedPrincipal principal,
            UUID deliveryId,
            RecordAttemptCommand command,
            String ipAddress
    ) {
        UUID companyId = helper.requireCompanyId(principal);
        companyManagementPort.requireActiveCompany(companyId);
        tenantContextPort.applyTransactionTenantContext(companyId);

        DeliveryEntity delivery = deliveryRepository.findByIdAndCompanyIdForUpdate(deliveryId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Delivery", deliveryId));
        helper.enforceMutationAccess(principal, delivery);

        AttemptStatus attemptStatus = helper.parseAttemptStatus(command.attemptStatus());
        String reason = helper.trimToNull(command.failureReason());
        String notes = helper.trimToNull(command.notes());
        boolean markFailed = Boolean.TRUE.equals(command.markAsFailed());

        Instant now = Instant.now();
        DeliveryStatus previous = delivery.recordAttempt(markFailed, reason, now);
        List<DeliveryAttemptEntity> existingAttempts = attemptRepository
                .findAllByCompanyIdAndDeliveryIdOrderByAttemptNumberAsc(companyId, delivery.getId());
        int nextAttemptNumber = existingAttempts.isEmpty()
                ? 1
                : existingAttempts.getLast().getAttemptNumber() + 1;

        attemptRepository.save(new DeliveryAttemptEntity(
                companyId,
                delivery.getId(),
                nextAttemptNumber,
                attemptStatus,
                now,
                delivery.getAssignedPersonnelMembershipId(),
                reason,
                notes,
                command.nextAttemptAt(),
                principal.principalId()
        ));
        deliveryRepository.save(delivery);

        helper.recordStatusHistory(
                companyId,
                delivery.getId(),
                previous,
                delivery.getDeliveryStatus(),
                "Delivery attempt #" + nextAttemptNumber + " (" + attemptStatus.name() + "): " + reason,
                notes,
                principal.principalId(),
                principal.actorType(),
                delivery.getAssignedPersonnelMembershipId(),
                now
        );
        outboxEventPublisher.publish(new OutboxEventRequest(
                companyId, "Delivery", delivery.getId(), "DELIVERY_ATTEMPT_RECORDED",
                Map.of(
                        "deliveryId", delivery.getId(),
                        "attemptNumber", nextAttemptNumber,
                        "attemptStatus", attemptStatus.name(),
                        "deliveryStatus", delivery.getDeliveryStatus().name()
                )
        ));
        auditEventPublisher.record(AuditEventRequest.success(
                companyId, principal.principalId(), principal.actorType(),
                "DELIVERY_ATTEMPT_RECORDED", "Delivery", delivery.getId(),
                null,
                Map.of("attemptNumber", nextAttemptNumber, "attemptStatus", attemptStatus.name()),
                ipAddress
        ));

        return loadDetail(companyId, delivery);
    }

    @Override
    @Transactional
    public DeliveryDetailView completeDelivery(
            AuthenticatedPrincipal principal,
            UUID deliveryId,
            CompleteDeliveryCommand command,
            String ipAddress
    ) {
        UUID companyId = helper.requireCompanyId(principal);
        companyManagementPort.requireActiveCompany(companyId);
        tenantContextPort.applyTransactionTenantContext(companyId);

        DeliveryEntity delivery = deliveryRepository.findByIdAndCompanyIdForUpdate(deliveryId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Delivery", deliveryId));
        helper.enforceMutationAccess(principal, delivery);

        if (delivery.getDeliveryStatus() == DeliveryStatus.DELIVERED
                || podRepository.findByCompanyIdAndDeliveryId(companyId, delivery.getId()).isPresent()) {
            throw new ConflictException(
                    "DELIVERY_ALREADY_COMPLETED",
                    "Delivery " + delivery.getDeliveryNumber() + " has already been completed"
            );
        }

        Instant now = Instant.now();
        String notes = command != null ? helper.trimToNull(command.confirmationNotes()) : null;
        ProofOfDeliveryEntity pod = new ProofOfDeliveryEntity(
                companyId,
                delivery.getId(),
                command != null ? command.receivedByName() : null,
                command != null ? command.signatureReference() : null,
                command != null ? command.photoReference() : null,
                notes,
                principal.principalId(),
                now
        );

        DeliveryStatus previous = delivery.completeDelivery(now, notes);
        podRepository.save(pod);
        deliveryRepository.save(delivery);

        List<DeliveryAssignmentEntity> assignments = assignmentRepository
                .findAllByCompanyIdAndDeliveryIdOrderByAssignedAtAsc(companyId, delivery.getId());
        for (DeliveryAssignmentEntity assignment : assignments) {
            if (assignment.getAssignmentStatus() == AssignmentStatus.ACTIVE) {
                assignment.markCompleted(now);
                assignmentRepository.save(assignment);
            }
        }

        List<DeliveryAttemptEntity> existingAttempts = attemptRepository
                .findAllByCompanyIdAndDeliveryIdOrderByAttemptNumberAsc(companyId, delivery.getId());
        int finalAttemptNumber = existingAttempts.isEmpty()
                ? 1
                : existingAttempts.getLast().getAttemptNumber() + 1;
        attemptRepository.save(new DeliveryAttemptEntity(
                companyId,
                delivery.getId(),
                finalAttemptNumber,
                AttemptStatus.SUCCEEDED,
                now,
                delivery.getAssignedPersonnelMembershipId(),
                null,
                notes,
                null,
                principal.principalId()
        ));

        FulfillmentDispatchView fulfillment = fulfillmentDeliveryPort.requireDispatchedFulfillment(
                companyId, delivery.getFulfillmentId()
        );
        Map<UUID, BigDecimal> deliveredByOrderItemId = new LinkedHashMap<>();
        for (DispatchedItemView item : fulfillment.items()) {
            deliveredByOrderItemId.merge(item.orderItemId(), item.dispatchedQuantity(), BigDecimal::add);
        }

        String updatedOrderStatus = orderDeliveryPort.applyDeliveryProgress(
                companyId,
                delivery.getSalesOrderId(),
                deliveredByOrderItemId,
                "Delivery " + delivery.getDeliveryNumber() + " confirmed with Proof of Delivery",
                principal.principalId(),
                principal.actorType(),
                now
        );

        helper.recordStatusHistory(
                companyId,
                delivery.getId(),
                previous,
                DeliveryStatus.DELIVERED,
                "Delivered and confirmed by " + pod.getReceivedByName(),
                notes,
                principal.principalId(),
                principal.actorType(),
                delivery.getAssignedPersonnelMembershipId(),
                now
        );
        outboxEventPublisher.publish(new OutboxEventRequest(
                companyId, "Delivery", delivery.getId(), "DELIVERY_COMPLETED",
                Map.of(
                        "deliveryId", delivery.getId(),
                        "deliveryNumber", delivery.getDeliveryNumber(),
                        "salesOrderId", delivery.getSalesOrderId(),
                        "orderStatus", updatedOrderStatus
                )
        ));
        auditEventPublisher.record(AuditEventRequest.success(
                companyId, principal.principalId(), principal.actorType(),
                "DELIVERY_COMPLETED", "Delivery", delivery.getId(),
                null,
                Map.of("deliveryNumber", delivery.getDeliveryNumber(), "orderStatus", updatedOrderStatus),
                ipAddress
        ));

        return loadDetail(companyId, delivery);
    }

    @Override
    @Transactional
    public DeliveryDetailView failDelivery(
            AuthenticatedPrincipal principal,
            UUID deliveryId,
            FailDeliveryCommand command,
            String ipAddress
    ) {
        UUID companyId = helper.requireCompanyId(principal);
        companyManagementPort.requireActiveCompany(companyId);
        tenantContextPort.applyTransactionTenantContext(companyId);

        DeliveryEntity delivery = deliveryRepository.findByIdAndCompanyIdForUpdate(deliveryId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Delivery", deliveryId));
        helper.enforceMutationAccess(principal, delivery);

        boolean returnedToSender = command != null && Boolean.TRUE.equals(command.returnedToSender());
        String reason = command != null ? helper.trimToNull(command.failureReason()) : null;
        String notes = command != null ? helper.trimToNull(command.notes()) : null;

        Instant now = Instant.now();
        DeliveryStatus previous = delivery.failDelivery(reason, returnedToSender, now, notes);
        deliveryRepository.save(delivery);

        if (returnedToSender) {
            List<DeliveryAssignmentEntity> assignments = assignmentRepository
                    .findAllByCompanyIdAndDeliveryIdOrderByAssignedAtAsc(companyId, delivery.getId());
            for (DeliveryAssignmentEntity assignment : assignments) {
                if (assignment.getAssignmentStatus() == AssignmentStatus.ACTIVE) {
                    assignment.cancel(now);
                    assignmentRepository.save(assignment);
                }
            }
        }

        List<DeliveryAttemptEntity> existingAttempts = attemptRepository
                .findAllByCompanyIdAndDeliveryIdOrderByAttemptNumberAsc(companyId, delivery.getId());
        int nextAttemptNumber = existingAttempts.isEmpty()
                ? 1
                : existingAttempts.getLast().getAttemptNumber() + 1;
        attemptRepository.save(new DeliveryAttemptEntity(
                companyId,
                delivery.getId(),
                nextAttemptNumber,
                AttemptStatus.FAILED,
                now,
                delivery.getAssignedPersonnelMembershipId(),
                delivery.getFailureReason(),
                notes,
                null,
                principal.principalId()
        ));

        helper.recordStatusHistory(
                companyId,
                delivery.getId(),
                previous,
                delivery.getDeliveryStatus(),
                delivery.getFailureReason(),
                notes,
                principal.principalId(),
                principal.actorType(),
                delivery.getAssignedPersonnelMembershipId(),
                now
        );
        outboxEventPublisher.publish(new OutboxEventRequest(
                companyId, "Delivery", delivery.getId(), "DELIVERY_FAILED",
                Map.of(
                        "deliveryId", delivery.getId(),
                        "deliveryNumber", delivery.getDeliveryNumber(),
                        "deliveryStatus", delivery.getDeliveryStatus().name(),
                        "failureReason", delivery.getFailureReason(),
                        "salesOrderId", delivery.getSalesOrderId()
                )
        ));
        auditEventPublisher.record(AuditEventRequest.success(
                companyId, principal.principalId(), principal.actorType(),
                "DELIVERY_FAILED", "Delivery", delivery.getId(),
                null,
                Map.of("deliveryStatus", delivery.getDeliveryStatus().name(), "failureReason", delivery.getFailureReason()),
                ipAddress
        ));

        return loadDetail(companyId, delivery);
    }

    @Override
    @Transactional(readOnly = true)
    public CustomerOrderTrackingView getCustomerOrderTracking(AuthenticatedPrincipal principal, UUID orderId) {
        helper.requireCustomerPortalPrincipal(principal);
        List<UUID> linkedCustomerIds = customerLookupPort.findLinkedCustomerIds(principal.principalId());
        OrderForDeliveryView order = orderDeliveryPort.findOrderForPortalTracking(
                principal.principalId(), linkedCustomerIds, orderId
        ).orElseThrow(() -> new ResourceNotFoundException("SalesOrder", orderId));

        tenantContextPort.applyTransactionTenantContext(order.companyId());
        List<DeliveryEntity> deliveries = deliveryRepository
                .findAllByCompanyIdAndSalesOrderIdOrderByCreatedAtAsc(order.companyId(), order.orderId());
        List<CustomerShipmentTrackingView> shipments = deliveries.stream()
                .map(d -> {
                    List<DeliveryAttemptEntity> attempts = attemptRepository
                            .findAllByCompanyIdAndDeliveryIdOrderByAttemptNumberAsc(order.companyId(), d.getId());
                    ProofOfDeliveryEntity pod = podRepository
                            .findByCompanyIdAndDeliveryId(order.companyId(), d.getId())
                            .orElse(null);
                    return helper.toCustomerTrackingView(d, attempts, pod);
                })
                .toList();

        return new CustomerOrderTrackingView(
                order.orderId(),
                order.orderNumber(),
                order.status(),
                order.deliveryAddressSnapshot(),
                order.createdAt(),
                order.confirmedAt(),
                shipments
        );
    }

    private void verifyEligibleDeliveryPersonnel(UUID companyId, UUID personnelMembershipId) {
        CompanyMembershipView membership = membershipService.findMembershipInCompany(companyId, personnelMembershipId)
                .orElseThrow(() -> new BusinessRuleException(
                        "INVALID_DELIVERY_PERSONNEL",
                        "Delivery personnel membership " + personnelMembershipId + " does not belong to active company"
                ));
        if (!"ACTIVE".equals(membership.status())) {
            throw new BusinessRuleException(
                    "INACTIVE_DELIVERY_PERSONNEL",
                    "Assigned delivery personnel membership is not ACTIVE"
            );
        }
        if (!membership.roles().contains(SystemRoleCodes.DELIVERY_PERSONNEL)) {
            throw new BusinessRuleException(
                    "INVALID_DELIVERY_PERSONNEL_ROLE",
                    "Assigned user must hold the DELIVERY_PERSONNEL role"
            );
        }
    }

    private void applyAssignmentInternal(
            UUID companyId,
            DeliveryEntity delivery,
            UUID personnelMembershipId,
            Instant scheduledAt,
            String notes,
            AuthenticatedPrincipal principal,
            Instant now
    ) {
        DeliveryStatus previous = delivery.assignPersonnel(personnelMembershipId, scheduledAt, notes);

        List<DeliveryAssignmentEntity> existing = assignmentRepository
                .findAllByCompanyIdAndDeliveryIdOrderByAssignedAtAsc(companyId, delivery.getId());
        for (DeliveryAssignmentEntity a : existing) {
            if (a.getAssignmentStatus() == AssignmentStatus.ACTIVE) {
                a.markReassigned(now);
                assignmentRepository.save(a);
            }
        }
        assignmentRepository.save(new DeliveryAssignmentEntity(
                companyId,
                delivery.getId(),
                personnelMembershipId,
                principal.principalId(),
                now,
                notes
        ));

        helper.recordStatusHistory(
                companyId,
                delivery.getId(),
                previous,
                DeliveryStatus.ASSIGNED,
                existing.isEmpty() ? "Delivery personnel assigned" : "Delivery personnel reassigned",
                notes,
                principal.principalId(),
                principal.actorType(),
                personnelMembershipId,
                now
        );
    }

    private DeliveryDetailView loadDetail(UUID companyId, DeliveryEntity delivery) {
        OrderForDeliveryView order = orderDeliveryPort.requireOrderForDelivery(companyId, delivery.getSalesOrderId());
        FulfillmentDispatchView fulfillment = fulfillmentDeliveryPort.requireDispatchedFulfillment(
                companyId, delivery.getFulfillmentId()
        );
        List<DeliveryAssignmentEntity> assignments = assignmentRepository
                .findAllByCompanyIdAndDeliveryIdOrderByAssignedAtAsc(companyId, delivery.getId());
        List<DeliveryAttemptEntity> attempts = attemptRepository
                .findAllByCompanyIdAndDeliveryIdOrderByAttemptNumberAsc(companyId, delivery.getId());
        ProofOfDeliveryEntity pod = podRepository
                .findByCompanyIdAndDeliveryId(companyId, delivery.getId())
                .orElse(null);
        List<DeliveryStatusHistoryEntity> history = historyRepository
                .findAllByCompanyIdAndDeliveryIdOrderByOccurredAtAsc(companyId, delivery.getId());
        return helper.toDetailView(
                delivery,
                order.orderNumber(),
                fulfillment.fulfillmentNumber(),
                assignments,
                attempts,
                pod,
                history
        );
    }
}

