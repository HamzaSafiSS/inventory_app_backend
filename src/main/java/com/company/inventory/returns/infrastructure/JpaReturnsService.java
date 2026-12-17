package com.company.inventory.returns.infrastructure;

import com.company.inventory.audit.application.AuditEventPublisher;
import com.company.inventory.audit.application.AuditEventRequest;
import com.company.inventory.background.application.OutboxEventPublisher;
import com.company.inventory.background.application.OutboxEventRequest;
import com.company.inventory.common.api.PagedResponse;
import com.company.inventory.common.application.security.AuthenticatedPrincipal;
import com.company.inventory.common.domain.MoneyConstants;
import com.company.inventory.common.exception.BusinessRuleException;
import com.company.inventory.common.exception.ConflictException;
import com.company.inventory.common.exception.ForbiddenException;
import com.company.inventory.common.exception.ResourceNotFoundException;
import com.company.inventory.inventory.application.InventoryOperationsPort;
import com.company.inventory.inventory.application.InventoryOperationsPort.OriginalDispatchCostView;
import com.company.inventory.inventory.application.InventoryOperationsPort.ReceiveReturnedGoodsCommand;
import com.company.inventory.order.application.OrderReturnsPort;
import com.company.inventory.order.application.OrderReturnsPort.OrderForReturnView;
import com.company.inventory.order.application.OrderReturnsPort.OrderReturnItemView;
import com.company.inventory.organization.application.WarehouseLookupPort;
import com.company.inventory.payment.application.PaymentRefundPort;
import com.company.inventory.returns.application.ReturnsService;
import com.company.inventory.returns.domain.Disposition;
import com.company.inventory.returns.domain.RefundEntity;
import com.company.inventory.returns.domain.RefundItemEntity;
import com.company.inventory.returns.domain.RefundStatus;
import com.company.inventory.returns.domain.ReturnInspectionEntity;
import com.company.inventory.returns.domain.ReturnItemEntity;
import com.company.inventory.returns.domain.ReturnRequestEntity;
import com.company.inventory.returns.domain.ReturnStatus;
import com.company.inventory.tenant.application.CompanyManagementPort;
import com.company.inventory.tenant.application.TenantContextPort;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
class JpaReturnsService implements ReturnsService {

    private static final Set<String> RETURNABLE_ORDER_STATUSES =
            Set.of("PARTIALLY_DISPATCHED", "DISPATCHED", "DELIVERED");
    private static final Set<ReturnStatus> OPEN_RETURN_STATUSES =
            Set.of(ReturnStatus.REQUESTED, ReturnStatus.APPROVED, ReturnStatus.RECEIVED);
    private static final Set<RefundStatus> COMMITTED_REFUND_STATUSES =
            Set.of(RefundStatus.PENDING, RefundStatus.APPROVED, RefundStatus.RECORDED);

    private final ReturnRequestRepository returnRequestRepository;
    private final ReturnItemRepository returnItemRepository;
    private final ReturnInspectionRepository returnInspectionRepository;
    private final RefundRepository refundRepository;
    private final RefundItemRepository refundItemRepository;
    private final ReturnsSupportHelper helper;
    private final OrderReturnsPort orderReturnsPort;
    private final InventoryOperationsPort inventoryOperationsPort;
    private final PaymentRefundPort paymentRefundPort;
    private final WarehouseLookupPort warehouseLookupPort;
    private final CompanyManagementPort companyManagementPort;
    private final TenantContextPort tenantContextPort;
    private final OutboxEventPublisher outboxEventPublisher;
    private final AuditEventPublisher auditEventPublisher;

    JpaReturnsService(
            ReturnRequestRepository returnRequestRepository,
            ReturnItemRepository returnItemRepository,
            ReturnInspectionRepository returnInspectionRepository,
            RefundRepository refundRepository,
            RefundItemRepository refundItemRepository,
            ReturnsSupportHelper helper,
            OrderReturnsPort orderReturnsPort,
            InventoryOperationsPort inventoryOperationsPort,
            PaymentRefundPort paymentRefundPort,
            WarehouseLookupPort warehouseLookupPort,
            CompanyManagementPort companyManagementPort,
            TenantContextPort tenantContextPort,
            OutboxEventPublisher outboxEventPublisher,
            AuditEventPublisher auditEventPublisher
    ) {
        this.returnRequestRepository = returnRequestRepository;
        this.returnItemRepository = returnItemRepository;
        this.returnInspectionRepository = returnInspectionRepository;
        this.refundRepository = refundRepository;
        this.refundItemRepository = refundItemRepository;
        this.helper = helper;
        this.orderReturnsPort = orderReturnsPort;
        this.inventoryOperationsPort = inventoryOperationsPort;
        this.paymentRefundPort = paymentRefundPort;
        this.warehouseLookupPort = warehouseLookupPort;
        this.companyManagementPort = companyManagementPort;
        this.tenantContextPort = tenantContextPort;
        this.outboxEventPublisher = outboxEventPublisher;
        this.auditEventPublisher = auditEventPublisher;
    }

    // ------------------------------------------------------------------
    // Return requests
    // ------------------------------------------------------------------

    @Override
    @Transactional(readOnly = true)
    public PagedResponse<ReturnView> listReturns(
            AuthenticatedPrincipal principal,
            UUID salesOrderId,
            String status,
            String search,
            Pageable pageable
    ) {
        UUID companyId = helper.requireCompanyId(principal);
        tenantContextPort.applyTransactionTenantContext(companyId);

        ReturnStatus parsedStatus = helper.parseReturnStatus(status);
        String q = helper.trimToNull(search);

        Specification<ReturnRequestEntity> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("companyId"), companyId));
            if (salesOrderId != null) {
                predicates.add(cb.equal(root.get("salesOrderId"), salesOrderId));
            }
            if (parsedStatus != null) {
                predicates.add(cb.equal(root.get("returnStatus"), parsedStatus));
            }
            if (q != null) {
                String pattern = "%" + q.toLowerCase(Locale.ROOT) + "%";
                predicates.add(cb.or(
                        cb.like(cb.lower(root.get("returnNumber")), pattern),
                        cb.like(cb.lower(root.get("orderNumberSnapshot")), pattern),
                        cb.like(cb.lower(root.get("customerNameSnapshot")), pattern)
                ));
            }
            if (!principal.companyWideLocationAccess()) {
                if (principal.allowedWarehouseIds().isEmpty()) {
                    predicates.add(cb.disjunction());
                } else {
                    Subquery<UUID> subquery = query.subquery(UUID.class);
                    Root<ReturnItemEntity> itemRoot = subquery.from(ReturnItemEntity.class);
                    subquery.select(itemRoot.get("returnRequestId"))
                            .where(cb.and(
                                    cb.equal(itemRoot.get("companyId"), companyId),
                                    itemRoot.get("receivingWarehouseId").in(principal.allowedWarehouseIds())
                            ));
                    predicates.add(root.get("id").in(subquery));
                }
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };

        Page<ReturnRequestEntity> page = returnRequestRepository.findAll(spec, pageable);
        return PagedResponse.from(page.map(helper::toReturnView));
    }

    @Override
    @Transactional(readOnly = true)
    public ReturnDetailView getReturn(AuthenticatedPrincipal principal, UUID returnId) {
        UUID companyId = helper.requireCompanyId(principal);
        tenantContextPort.applyTransactionTenantContext(companyId);
        ReturnRequestEntity request = returnRequestRepository.findByIdAndCompanyId(returnId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("ReturnRequest", returnId));
        return loadDetail(principal, companyId, request);
    }

    @Override
    @Transactional
    public ReturnDetailView createReturn(
            AuthenticatedPrincipal principal,
            CreateReturnCommand command,
            String ipAddress
    ) {
        UUID companyId = helper.requireCompanyId(principal);
        companyManagementPort.requireActiveCompany(companyId);
        tenantContextPort.applyTransactionTenantContext(companyId);

        if (command.salesOrderId() == null) {
            throw new BusinessRuleException("SALES_ORDER_REQUIRED", "A return must reference an original sales order");
        }
        if (command.items() == null || command.items().isEmpty()) {
            throw new BusinessRuleException("RETURN_ITEMS_REQUIRED", "At least one return item is required");
        }

        OrderForReturnView order = orderReturnsPort.requireOrderForReturn(companyId, command.salesOrderId());
        if (!RETURNABLE_ORDER_STATUSES.contains(order.status())) {
            throw new BusinessRuleException(
                    "ORDER_NOT_RETURNABLE",
                    "Order " + order.orderNumber() + " is in status " + order.status()
                            + "; only dispatched or delivered orders can be returned"
            );
        }
        Map<UUID, OrderReturnItemView> orderItems = order.items().stream()
                .collect(Collectors.toMap(OrderReturnItemView::orderItemId, Function.identity()));

        String returnNumber = helper.trimToNull(command.returnNumber());
        if (returnNumber == null) {
            returnNumber = helper.generateNumber("RET");
        } else if (returnRequestRepository.existsByCompanyIdAndReturnNumberIgnoreCase(companyId, returnNumber)) {
            throw new ConflictException("DUPLICATE_RETURN_NUMBER", "Return number already exists: " + returnNumber);
        }

        String reason = helper.trimToNull(command.returnReason());
        if (reason == null) {
            throw new BusinessRuleException("RETURN_REASON_REQUIRED", "A return reason is required");
        }

        ReturnRequestEntity request = new ReturnRequestEntity(
                companyId,
                order.orderId(),
                order.customerId(),
                returnNumber,
                order.orderNumber(),
                order.customerNameSnapshot(),
                reason,
                order.currency(),
                principal.principalId(),
                helper.trimToNull(command.notes())
        );
        returnRequestRepository.saveAndFlush(request);

        Set<UUID> seen = new LinkedHashSet<>();
        List<ReturnItemEntity> items = new ArrayList<>();
        for (CreateReturnItemCommand itemCommand : command.items()) {
            if (itemCommand.salesOrderItemId() == null) {
                throw new BusinessRuleException("ORDER_ITEM_REQUIRED", "salesOrderItemId is required for every return item");
            }
            if (!seen.add(itemCommand.salesOrderItemId())) {
                throw new BusinessRuleException(
                        "DUPLICATE_RETURN_ITEM",
                        "Order item " + itemCommand.salesOrderItemId() + " appears more than once in the return request"
                );
            }
            OrderReturnItemView orderItem = orderItems.get(itemCommand.salesOrderItemId());
            if (orderItem == null) {
                throw new BusinessRuleException(
                        "ORDER_ITEM_NOT_FOUND",
                        "Order item " + itemCommand.salesOrderItemId() + " does not belong to order " + order.orderId()
                );
            }
            BigDecimal requested = MoneyConstants.normalizeStorageAmount(itemCommand.quantity());
            if (requested == null || requested.compareTo(BigDecimal.ZERO) <= 0) {
                throw new BusinessRuleException("INVALID_QUANTITY", "Return quantity must be greater than zero");
            }
            BigDecimal openQuantity = returnItemRepository.sumOpenRequestedQuantity(
                    companyId, orderItem.orderItemId(), OPEN_RETURN_STATUSES);
            BigDecimal returnable = MoneyConstants.normalizeStorageAmount(
                    orderItem.dispatchedQuantity()
                            .subtract(orderItem.returnedQuantity())
                            .subtract(openQuantity)
            );
            if (requested.compareTo(returnable) > 0) {
                throw new BusinessRuleException(
                        "RETURN_QUANTITY_EXCEEDS_ELIGIBLE",
                        "Requested return quantity (" + requested + ") for SKU " + orderItem.skuSnapshot()
                                + " exceeds the eligible quantity (" + returnable + ")"
                );
            }
            warehouseLookupPort.requireWarehouse(companyId, orderItem.warehouseId());
            items.add(new ReturnItemEntity(
                    companyId,
                    request.getId(),
                    orderItem.orderItemId(),
                    orderItem.productVariantId(),
                    orderItem.warehouseId(),
                    orderItem.skuSnapshot(),
                    orderItem.productNameSnapshot(),
                    orderItem.variantNameSnapshot(),
                    requested,
                    helper.parseReturnCondition(itemCommand.returnCondition()),
                    order.currency(),
                    null
            ));
        }
        returnItemRepository.saveAll(items);

        publishReturnEvent(companyId, request, "RETURN_REQUESTED", Map.of(
                "returnNumber", request.getReturnNumber(),
                "salesOrderId", request.getSalesOrderId(),
                "customerId", request.getCustomerId(),
                "status", request.getReturnStatus().name(),
                "itemCount", items.size()
        ), principal, ipAddress);

        return loadDetail(principal, companyId, request);
    }

    @Override
    @Transactional
    public ReturnDetailView approveReturn(
            AuthenticatedPrincipal principal,
            UUID returnId,
            DecisionCommand command,
            String ipAddress
    ) {
        UUID companyId = helper.requireCompanyId(principal);
        tenantContextPort.applyTransactionTenantContext(companyId);
        ReturnRequestEntity request = requireReturnForUpdate(companyId, returnId);
        enforceItemAccess(principal, companyId, request.getId());

        Instant now = Instant.now();
        request.approve(principal.principalId(), now);
        List<ReturnItemEntity> items = itemsOf(companyId, request.getId());
        items.forEach(ReturnItemEntity::approve);
        returnItemRepository.saveAll(items);

        if (command != null && helper.trimToNull(command.notes()) != null) {
            request = appendNote(request, command.notes());
        }
        returnRequestRepository.save(request);

        publishReturnEvent(companyId, request, "RETURN_APPROVED", Map.of(
                "returnNumber", request.getReturnNumber(),
                "salesOrderId", request.getSalesOrderId(),
                "customerId", request.getCustomerId(),
                "status", request.getReturnStatus().name()
        ), principal, ipAddress);
        return loadDetail(principal, companyId, request);
    }

    @Override
    @Transactional
    public ReturnDetailView rejectReturn(
            AuthenticatedPrincipal principal,
            UUID returnId,
            RejectReturnCommand command,
            String ipAddress
    ) {
        UUID companyId = helper.requireCompanyId(principal);
        tenantContextPort.applyTransactionTenantContext(companyId);
        ReturnRequestEntity request = requireReturnForUpdate(companyId, returnId);
        enforceItemAccess(principal, companyId, request.getId());

        if (command == null || helper.trimToNull(command.reason()) == null) {
            throw new BusinessRuleException("REJECTION_REASON_REQUIRED", "A rejection reason is required");
        }
        request.reject(principal.principalId(), command.reason(), Instant.now());
        returnRequestRepository.save(request);

        publishReturnEvent(companyId, request, "RETURN_REJECTED", Map.of(
                "returnNumber", request.getReturnNumber(),
                "salesOrderId", request.getSalesOrderId(),
                "customerId", request.getCustomerId(),
                "status", request.getReturnStatus().name(),
                "reason", command.reason().trim()
        ), principal, ipAddress);
        return loadDetail(principal, companyId, request);
    }

    @Override
    @Transactional
    public ReturnDetailView inspectReturn(
            AuthenticatedPrincipal principal,
            UUID returnId,
            InspectReturnCommand command,
            String ipAddress
    ) {
        UUID companyId = helper.requireCompanyId(principal);
        tenantContextPort.applyTransactionTenantContext(companyId);
        ReturnRequestEntity request = requireReturnForUpdate(companyId, returnId);
        enforceItemAccess(principal, companyId, request.getId());

        if (!request.isInspectable()) {
            throw new BusinessRuleException(
                    "RETURN_NOT_INSPECTABLE",
                    "Return must be APPROVED before inspection; current status is " + request.getReturnStatus()
            );
        }
        if (command == null || command.items() == null || command.items().isEmpty()) {
            throw new BusinessRuleException("INSPECTION_ITEMS_REQUIRED", "At least one inspection item is required");
        }

        Map<UUID, ReturnItemEntity> itemsById = itemsOf(companyId, request.getId()).stream()
                .collect(Collectors.toMap(ReturnItemEntity::getId, Function.identity()));
        Instant now = Instant.now();
        Map<UUID, BigDecimal> returnedByOrderItemId = new LinkedHashMap<>();
        List<ReturnInspectionEntity> inspections = new ArrayList<>();
        List<ReturnItemEntity> updatedItems = new ArrayList<>();

        for (InspectItemCommand itemCommand : command.items()) {
            if (itemCommand.returnItemId() == null) {
                throw new BusinessRuleException("RETURN_ITEM_REQUIRED", "returnItemId is required for every inspection item");
            }
            ReturnItemEntity item = itemsById.get(itemCommand.returnItemId());
            if (item == null) {
                throw new BusinessRuleException(
                        "RETURN_ITEM_NOT_FOUND",
                        "Return item " + itemCommand.returnItemId() + " does not belong to return " + returnId
                );
            }
            if (item.isInspected()) {
                throw new ConflictException(
                        "RETURN_ITEM_ALREADY_INSPECTED",
                        "Return item " + item.getSkuSnapshot() + " has already been inspected"
                );
            }

            BigDecimal received = nonNegative(itemCommand.receivedQuantity(), "receivedQuantity");
            BigDecimal restocked = nonNegative(itemCommand.restockedQuantity(), "restockedQuantity");
            BigDecimal damaged = nonNegative(itemCommand.damagedQuantity(), "damagedQuantity");
            BigDecimal quarantined = nonNegative(itemCommand.quarantinedQuantity(), "quarantinedQuantity");
            BigDecimal rejected = nonNegative(itemCommand.rejectedQuantity(), "rejectedQuantity");

            if (received.compareTo(BigDecimal.ZERO) <= 0) {
                throw new BusinessRuleException("INVALID_QUANTITY", "Received quantity must be greater than zero");
            }
            if (received.compareTo(item.getApprovedQuantity()) > 0) {
                throw new BusinessRuleException(
                        "RETURN_RECEIVED_EXCEEDS_APPROVED",
                        "Received quantity (" + received + ") exceeds the approved quantity ("
                                + item.getApprovedQuantity() + ")"
                );
            }
            BigDecimal disposedTotal = restocked.add(damaged).add(quarantined).add(rejected);
            if (disposedTotal.compareTo(received) != 0) {
                throw new BusinessRuleException(
                        "RETURN_DISPOSITION_MISMATCH",
                        "Restocked, damaged, quarantined, and rejected quantities must equal the received quantity"
                );
            }

            Disposition disposition =
                    resolveDisposition(helper.parseDisposition(itemCommand.disposition()), restocked, damaged, quarantined, rejected);

            BigDecimal unitCost = null;
            UUID originCostLayerId = null;
            boolean touchesInventory = restocked.compareTo(BigDecimal.ZERO) > 0
                    || damaged.compareTo(BigDecimal.ZERO) > 0
                    || quarantined.compareTo(BigDecimal.ZERO) > 0;
            if (touchesInventory) {
                Optional<OriginalDispatchCostView> originalCost = inventoryOperationsPort.findOriginalDispatchCost(
                        companyId,
                        request.getSalesOrderId(),
                        item.getReceivingWarehouseId(),
                        item.getProductVariantId()
                );
                unitCost = originalCost.map(OriginalDispatchCostView::unitCost).orElse(null);
                originCostLayerId = originalCost.map(OriginalDispatchCostView::originCostLayerId).orElse(null);
                if (unitCost == null && restocked.compareTo(BigDecimal.ZERO) > 0) {
                    throw new BusinessRuleException(
                            "ORIGINAL_DISPATCH_COST_NOT_FOUND",
                            "Cannot restock returned SKU " + item.getSkuSnapshot()
                                    + " without its original consumed acquisition cost"
                    );
                }
                if (unitCost == null) {
                    unitCost = MoneyConstants.normalizeStorageAmount(BigDecimal.ZERO);
                }
                inventoryOperationsPort.receiveReturnedGoods(new ReceiveReturnedGoodsCommand(
                        companyId,
                        item.getReceivingWarehouseId(),
                        item.getProductVariantId(),
                        restocked,
                        damaged,
                        quarantined,
                        unitCost,
                        item.getCurrency(),
                        originCostLayerId,
                        item.getId(),
                        helper.trimToNull(itemCommand.batchNumber()),
                        itemCommand.manufactureDate(),
                        itemCommand.expiryDate(),
                        safeSerials(itemCommand.restockedSerialNumbers()),
                        safeSerials(itemCommand.damagedSerialNumbers()),
                        safeSerials(itemCommand.quarantinedSerialNumbers()),
                        request.getId(),
                        request.getReturnNumber(),
                        "Customer return receipt for " + request.getReturnNumber(),
                        principal.principalId(),
                        principal.actorType(),
                        ipAddress
                ));
            } else if (hasAnyNonBlankSerial(
                    itemCommand.restockedSerialNumbers(),
                    itemCommand.damagedSerialNumbers(),
                    itemCommand.quarantinedSerialNumbers()
            )) {
                throw new BusinessRuleException(
                        "SERIAL_COUNT_MISMATCH",
                        "Serial numbers cannot be provided when no returned units enter inventory"
                );
            }

            item.recordInspection(received, restocked, damaged, quarantined, rejected, unitCost, originCostLayerId);
            updatedItems.add(item);
            inspections.add(new ReturnInspectionEntity(
                    companyId,
                    item.getId(),
                    principal.principalId(),
                    disposition,
                    restocked,
                    damaged,
                    quarantined,
                    rejected,
                    helper.trimToNull(itemCommand.inspectionNotes()),
                    now
            ));
            returnedByOrderItemId.merge(item.getSalesOrderItemId(), received, BigDecimal::add);
        }

        returnItemRepository.saveAll(updatedItems);
        returnInspectionRepository.saveAll(inspections);

        request.markReceived();
        List<ReturnItemEntity> allItems = itemsOf(companyId, request.getId());
        if (allItems.stream().allMatch(ReturnItemEntity::isInspected)) {
            request.markInspected();
        }
        returnRequestRepository.save(request);

        orderReturnsPort.applyReturnProgress(
                companyId,
                request.getSalesOrderId(),
                returnedByOrderItemId,
                "Return inspection recorded for " + request.getReturnNumber(),
                principal.principalId(),
                principal.actorType(),
                now
        );

        publishReturnEvent(companyId, request, "RETURN_INSPECTED", Map.of(
                "returnNumber", request.getReturnNumber(),
                "salesOrderId", request.getSalesOrderId(),
                "customerId", request.getCustomerId(),
                "status", request.getReturnStatus().name(),
                "inspectedItemCount", updatedItems.size()
        ), principal, ipAddress);
        return loadDetail(principal, companyId, request);
    }

    // ------------------------------------------------------------------
    // Refunds
    // ------------------------------------------------------------------

    @Override
    @Transactional(readOnly = true)
    public PagedResponse<RefundView> listRefunds(
            AuthenticatedPrincipal principal,
            UUID salesOrderId,
            UUID returnRequestId,
            String status,
            String search,
            Pageable pageable
    ) {
        UUID companyId = helper.requireCompanyId(principal);
        tenantContextPort.applyTransactionTenantContext(companyId);

        RefundStatus parsedStatus = helper.parseRefundStatus(status);
        String q = helper.trimToNull(search);

        Specification<RefundEntity> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("companyId"), companyId));
            if (salesOrderId != null) {
                predicates.add(cb.equal(root.get("salesOrderId"), salesOrderId));
            }
            if (returnRequestId != null) {
                predicates.add(cb.equal(root.get("returnRequestId"), returnRequestId));
            }
            if (parsedStatus != null) {
                predicates.add(cb.equal(root.get("refundStatus"), parsedStatus));
            }
            if (q != null) {
                String pattern = "%" + q.toLowerCase(Locale.ROOT) + "%";
                predicates.add(cb.or(
                        cb.like(cb.lower(root.get("refundReference")), pattern),
                        cb.like(cb.lower(root.get("paymentReference")), pattern)
                ));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };

        Page<RefundEntity> page = refundRepository.findAll(spec, pageable);
        Map<UUID, ReturnRequestEntity> requestCache = new LinkedHashMap<>();
        Page<RefundView> mapped = page.map(refund -> {
            ReturnRequestEntity request = requestCache.computeIfAbsent(
                    refund.getReturnRequestId(),
                    id -> returnRequestRepository.findByIdAndCompanyId(id, companyId).orElse(null)
            );
            return helper.toRefundView(
                    refund,
                    request != null ? request.getReturnNumber() : null,
                    request != null ? request.getOrderNumberSnapshot() : null
            );
        });
        return PagedResponse.from(mapped);
    }

    @Override
    @Transactional(readOnly = true)
    public RefundDetailView getRefund(AuthenticatedPrincipal principal, UUID refundId) {
        UUID companyId = helper.requireCompanyId(principal);
        tenantContextPort.applyTransactionTenantContext(companyId);
        RefundEntity refund = refundRepository.findByIdAndCompanyId(refundId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Refund", refundId));
        return loadRefundDetail(companyId, refund);
    }

    @Override
    @Transactional
    public RefundDetailView createRefund(
            AuthenticatedPrincipal principal,
            CreateRefundCommand command,
            String ipAddress
    ) {
        UUID companyId = helper.requireCompanyId(principal);
        companyManagementPort.requireActiveCompany(companyId);
        tenantContextPort.applyTransactionTenantContext(companyId);

        if (command.returnRequestId() == null) {
            throw new BusinessRuleException("RETURN_REQUEST_REQUIRED", "A refund must reference a return request");
        }
        if (command.items() == null || command.items().isEmpty()) {
            throw new BusinessRuleException("REFUND_ITEMS_REQUIRED", "At least one refund item is required");
        }
        ReturnRequestEntity request = requireReturnForUpdate(companyId, command.returnRequestId());
        if (request.getReturnStatus() != ReturnStatus.INSPECTED
                && request.getReturnStatus() != ReturnStatus.COMPLETED) {
            throw new BusinessRuleException(
                    "RETURN_NOT_INSPECTED",
                    "Refunds can only be created after return inspection; current status is " + request.getReturnStatus()
            );
        }

        Map<UUID, ReturnItemEntity> itemsById = itemsOf(companyId, request.getId()).stream()
                .collect(Collectors.toMap(ReturnItemEntity::getId, Function.identity()));

        String refundReference = helper.trimToNull(command.refundReference());
        if (refundReference == null) {
            refundReference = helper.generateNumber("RFD");
        } else if (refundRepository.existsByCompanyIdAndRefundReferenceIgnoreCase(companyId, refundReference)) {
            throw new ConflictException("DUPLICATE_REFUND_REFERENCE", "Refund reference already exists: " + refundReference);
        }

        String currency = helper.trimToNull(command.currency()) != null
                ? command.currency().trim().toUpperCase(Locale.ROOT)
                : request.getCurrency();

        BigDecimal orderPaid = paymentRefundPort.getOrderPaidAmount(companyId, request.getSalesOrderId())
                .totalPaidAmount();
        BigDecimal committed = refundRepository.sumCommittedRefundAmount(
                companyId, request.getSalesOrderId(), COMMITTED_REFUND_STATUSES);
        BigDecimal remaining = MoneyConstants.normalizeStorageAmount(
                orderPaid.subtract(committed != null ? committed : BigDecimal.ZERO));

        List<PendingRefundItem> pendingRefundItems = new ArrayList<>();
        BigDecimal totalRefundAmount = BigDecimal.ZERO;
        for (CreateRefundItemCommand itemCommand : command.items()) {
            ReturnItemEntity returnItem = itemsById.get(itemCommand.returnItemId());
            if (returnItem == null) {
                throw new BusinessRuleException(
                        "RETURN_ITEM_NOT_FOUND",
                        "Return item " + itemCommand.returnItemId() + " does not belong to return " + request.getId()
                );
            }
            BigDecimal quantity = MoneyConstants.normalizeStorageAmount(itemCommand.quantity());
            if (quantity == null || quantity.compareTo(BigDecimal.ZERO) <= 0) {
                throw new BusinessRuleException("INVALID_QUANTITY", "Refund quantity must be greater than zero");
            }
            BigDecimal alreadyRefunded = refundItemRepository.sumRefundedQuantity(
                    companyId, returnItem.getId(), RefundStatus.REJECTED);
            BigDecimal refundableQuantity = MoneyConstants.normalizeStorageAmount(
                    returnItem.getReceivedQuantity().subtract(alreadyRefunded));
            if (quantity.compareTo(refundableQuantity) > 0) {
                throw new BusinessRuleException(
                        "REFUND_QUANTITY_EXCEEDS_RETURNED",
                        "Refund quantity (" + quantity + ") for SKU " + returnItem.getSkuSnapshot()
                                + " exceeds the eligible returned quantity (" + refundableQuantity + ")"
                );
            }

            BigDecimal computedAmount = RefundItemEntity.computeRefundAmount(
                    itemCommand.productAmount(),
                    itemCommand.discountAdjustment(),
                    itemCommand.taxAdjustment(),
                    itemCommand.shippingAdjustment()
            );
            if (itemCommand.refundAmount() != null) {
                BigDecimal supplied = MoneyConstants.normalizeStorageAmount(itemCommand.refundAmount());
                if (supplied.compareTo(computedAmount) != 0) {
                    throw new BusinessRuleException(
                            "REFUND_AMOUNT_MISMATCH",
                            "Supplied refund amount (" + supplied + ") does not match the computed amount ("
                                    + computedAmount + ")"
                    );
                }
            }
            totalRefundAmount = totalRefundAmount.add(computedAmount);
            pendingRefundItems.add(new PendingRefundItem(
                    returnItem.getId(),
                    quantity,
                    MoneyConstants.normalizeStorageAmount(itemCommand.productAmount()),
                    MoneyConstants.normalizeStorageAmount(
                            itemCommand.discountAdjustment() != null ? itemCommand.discountAdjustment() : BigDecimal.ZERO),
                    MoneyConstants.normalizeStorageAmount(
                            itemCommand.taxAdjustment() != null ? itemCommand.taxAdjustment() : BigDecimal.ZERO),
                    MoneyConstants.normalizeStorageAmount(
                            itemCommand.shippingAdjustment() != null ? itemCommand.shippingAdjustment() : BigDecimal.ZERO),
                    computedAmount
            ));
        }

        totalRefundAmount = MoneyConstants.normalizeStorageAmount(totalRefundAmount);
        if (totalRefundAmount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessRuleException("INVALID_REFUND_AMOUNT", "Refund amount must be greater than zero");
        }
        if (totalRefundAmount.compareTo(remaining) > 0) {
            throw new BusinessRuleException(
                    "REFUND_EXCEEDS_ELIGIBLE_PAID",
                    "Refund amount (" + totalRefundAmount + ") exceeds the eligible refundable amount ("
                            + remaining + ")"
            );
        }

        RefundEntity refund = new RefundEntity(
                companyId,
                request.getId(),
                request.getSalesOrderId(),
                refundReference,
                currency,
                totalRefundAmount,
                helper.trimToNull(command.paymentReference()),
                helper.trimToNull(command.notes())
        );
        refundRepository.saveAndFlush(refund);

        List<RefundItemEntity> persisted = pendingRefundItems.stream()
                .map(i -> new RefundItemEntity(
                        companyId,
                        refund.getId(),
                        i.returnItemId(),
                        i.quantity(),
                        i.productAmount(),
                        i.discountAdjustment(),
                        i.taxAdjustment(),
                        i.shippingAdjustment(),
                        i.refundAmount(),
                        currency
                ))
                .toList();
        refundItemRepository.saveAll(persisted);

        outboxEventPublisher.publish(new OutboxEventRequest(
                companyId,
                "Refund",
                refund.getId(),
                "REFUND_CREATED",
                Map.of(
                        "refundReference", refund.getRefundReference(),
                        "returnRequestId", request.getId(),
                        "salesOrderId", request.getSalesOrderId(),
                        "refundAmount", refund.getRefundAmount(),
                        "currency", refund.getCurrency()
                )
        ));
        auditEventPublisher.record(AuditEventRequest.success(
                companyId,
                principal.principalId(),
                principal.actorType() != null ? principal.actorType() : "INTERNAL_USER",
                "REFUND_CREATED",
                "Refund",
                refund.getId(),
                null,
                Map.of(
                        "refundReference", refund.getRefundReference(),
                        "returnRequestId", request.getId(),
                        "refundAmount", refund.getRefundAmount()
                ),
                ipAddress
        ));

        return loadRefundDetail(companyId, refund);
    }

    @Override
    @Transactional
    public RefundDetailView recordRefund(
            AuthenticatedPrincipal principal,
            UUID refundId,
            RecordRefundCommand command,
            String ipAddress
    ) {
        UUID companyId = helper.requireCompanyId(principal);
        tenantContextPort.applyTransactionTenantContext(companyId);
        RefundEntity refund = refundRepository.findByIdAndCompanyIdForUpdate(refundId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Refund", refundId));

        Instant now = Instant.now();
        refund.record(
                principal.principalId(),
                now,
                command != null ? command.paymentReference() : null,
                command != null ? command.notes() : null
        );
        refundRepository.save(refund);

        ReturnRequestEntity request = returnRequestRepository
                .findByIdAndCompanyIdForUpdate(refund.getReturnRequestId(), companyId)
                .orElseThrow(() -> new ResourceNotFoundException("ReturnRequest", refund.getReturnRequestId()));
        request.complete(now);
        returnRequestRepository.save(request);

        outboxEventPublisher.publish(new OutboxEventRequest(
                companyId,
                "Refund",
                refund.getId(),
                "REFUND_RECORDED",
                Map.of(
                        "refundReference", refund.getRefundReference(),
                        "returnRequestId", request.getId(),
                        "salesOrderId", request.getSalesOrderId(),
                        "customerId", request.getCustomerId(),
                        "refundAmount", refund.getRefundAmount(),
                        "status", refund.getRefundStatus().name()
                )
        ));
        auditEventPublisher.record(AuditEventRequest.success(
                companyId,
                principal.principalId(),
                principal.actorType() != null ? principal.actorType() : "INTERNAL_USER",
                "REFUND_RECORDED",
                "Refund",
                refund.getId(),
                null,
                Map.of(
                        "refundReference", refund.getRefundReference(),
                        "refundAmount", refund.getRefundAmount(),
                        "returnStatus", request.getReturnStatus().name()
                ),
                ipAddress
        ));

        return loadRefundDetail(companyId, refund);
    }

    // ------------------------------------------------------------------
    // Internals
    // ------------------------------------------------------------------

    private ReturnRequestEntity requireReturnForUpdate(UUID companyId, UUID returnId) {
        return returnRequestRepository.findByIdAndCompanyIdForUpdate(returnId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("ReturnRequest", returnId));
    }

    private List<ReturnItemEntity> itemsOf(UUID companyId, UUID returnRequestId) {
        return returnItemRepository.findAllByCompanyIdAndReturnRequestIdOrderByCreatedAtAsc(
                companyId, returnRequestId);
    }

    private void enforceItemAccess(AuthenticatedPrincipal principal, UUID companyId, UUID returnRequestId) {
        if (principal.companyWideLocationAccess()) {
            return;
        }
        List<ReturnItemEntity> items = itemsOf(companyId, returnRequestId);
        boolean anyAccessible = items.stream()
                .anyMatch(i -> principal.allowedWarehouseIds().contains(i.getReceivingWarehouseId()));
        if (!anyAccessible) {
            throw new ForbiddenException("LOCATION_ACCESS_DENIED", "You do not have access to this return's warehouses");
        }
    }

    private ReturnDetailView loadDetail(
            AuthenticatedPrincipal principal,
            UUID companyId,
            ReturnRequestEntity request
    ) {
        enforceItemAccess(principal, companyId, request.getId());
        boolean includeCost = principal.hasPermission("INVENTORY_COST_VIEW");
        List<ReturnItemView> itemViews = itemsOf(companyId, request.getId()).stream()
                .map(item -> helper.toItemView(
                        item,
                        returnInspectionRepository.findAllByCompanyIdAndReturnItemIdOrderByInspectedAtAsc(
                                companyId, item.getId()),
                        includeCost
                ))
                .toList();
        return new ReturnDetailView(helper.toReturnView(request), itemViews);
    }

    private RefundDetailView loadRefundDetail(UUID companyId, RefundEntity refund) {
        ReturnRequestEntity request = returnRequestRepository
                .findByIdAndCompanyId(refund.getReturnRequestId(), companyId)
                .orElseThrow(() -> new ResourceNotFoundException("ReturnRequest", refund.getReturnRequestId()));
        List<RefundItemView> itemViews = refundItemRepository
                .findAllByCompanyIdAndRefundIdOrderByCreatedAtAsc(companyId, refund.getId())
                .stream()
                .map(helper::toRefundItemView)
                .toList();

        BigDecimal paid = paymentRefundPort.getOrderPaidAmount(companyId, refund.getSalesOrderId())
                .totalPaidAmount();
        BigDecimal committed = refundRepository.sumCommittedRefundAmount(
                companyId, refund.getSalesOrderId(), COMMITTED_REFUND_STATUSES);
        BigDecimal remaining = MoneyConstants.normalizeStorageAmount(
                paid.subtract(committed != null ? committed : BigDecimal.ZERO));

        return new RefundDetailView(
                helper.toRefundView(refund, request.getReturnNumber(), request.getOrderNumberSnapshot()),
                itemViews,
                paid,
                remaining
        );
    }

    private Disposition resolveDisposition(
            Disposition requested,
            BigDecimal restocked,
            BigDecimal damaged,
            BigDecimal quarantined,
            BigDecimal rejected
    ) {
        int categories = 0;
        if (restocked.compareTo(BigDecimal.ZERO) > 0) {
            categories++;
        }
        if (damaged.compareTo(BigDecimal.ZERO) > 0) {
            categories++;
        }
        if (quarantined.compareTo(BigDecimal.ZERO) > 0) {
            categories++;
        }
        if (rejected.compareTo(BigDecimal.ZERO) > 0) {
            categories++;
        }
        Disposition expected;
        if (categories > 1) {
            expected = Disposition.MIXED;
        } else if (restocked.compareTo(BigDecimal.ZERO) > 0) {
            expected = Disposition.RESTOCK;
        } else if (damaged.compareTo(BigDecimal.ZERO) > 0) {
            expected = Disposition.DAMAGED;
        } else if (quarantined.compareTo(BigDecimal.ZERO) > 0) {
            expected = Disposition.QUARANTINED;
        } else {
            expected = Disposition.REJECTED;
        }
        if (requested != expected) {
            throw new BusinessRuleException(
                    "INVALID_DISPOSITION",
                    "Disposition " + requested + " is inconsistent with the recorded inspection quantities; expected " + expected
            );
        }
        return requested;
    }

    private ReturnRequestEntity appendNote(ReturnRequestEntity request, String note) {
        return request.withAppendedNote(helper.trimToNull(note));
    }

    private void publishReturnEvent(
            UUID companyId,
            ReturnRequestEntity request,
            String action,
            Map<String, Object> payload,
            AuthenticatedPrincipal principal,
            String ipAddress
    ) {
        outboxEventPublisher.publish(new OutboxEventRequest(
                companyId,
                "ReturnRequest",
                request.getId(),
                action,
                payload
        ));
        auditEventPublisher.record(AuditEventRequest.success(
                companyId,
                principal.principalId(),
                principal.actorType() != null ? principal.actorType() : "INTERNAL_USER",
                action,
                "ReturnRequest",
                request.getId(),
                null,
                payload,
                ipAddress
        ));
    }

    private static List<String> safeSerials(List<String> serials) {
        return serials != null ? serials : List.of();
    }

    private static boolean hasAnyNonBlankSerial(
            List<String> restocked,
            List<String> damaged,
            List<String> quarantined
    ) {
        return List.of(safeSerials(restocked), safeSerials(damaged), safeSerials(quarantined)).stream()
                .flatMap(List::stream)
                .anyMatch(s -> s != null && !s.isBlank());
    }

    private static BigDecimal nonNegative(BigDecimal raw, String fieldName) {
        BigDecimal value = MoneyConstants.normalizeStorageAmount(raw != null ? raw : BigDecimal.ZERO);
        if (value.compareTo(BigDecimal.ZERO) < 0) {
            throw new BusinessRuleException("INVALID_QUANTITY", fieldName + " must not be negative");
        }
        return value;
    }

    private record PendingRefundItem(
            UUID returnItemId,
            BigDecimal quantity,
            BigDecimal productAmount,
            BigDecimal discountAdjustment,
            BigDecimal taxAdjustment,
            BigDecimal shippingAdjustment,
            BigDecimal refundAmount
    ) {
    }
}
