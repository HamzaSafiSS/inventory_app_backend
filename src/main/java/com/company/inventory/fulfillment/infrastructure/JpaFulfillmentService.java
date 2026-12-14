package com.company.inventory.fulfillment.infrastructure;

import com.company.inventory.audit.application.AuditEventPublisher;
import com.company.inventory.audit.application.AuditEventRequest;
import com.company.inventory.background.application.OutboxEventPublisher;
import com.company.inventory.background.application.OutboxEventRequest;
import com.company.inventory.catalog.application.CatalogLookupPort;
import com.company.inventory.catalog.application.CatalogLookupPort.TrackingConfigurationSummary;
import com.company.inventory.common.api.PagedResponse;
import com.company.inventory.common.application.security.AuthenticatedPrincipal;
import com.company.inventory.common.domain.MoneyConstants;
import com.company.inventory.common.exception.BusinessRuleException;
import com.company.inventory.common.exception.ConflictException;
import com.company.inventory.common.exception.ForbiddenException;
import com.company.inventory.common.exception.ResourceNotFoundException;
import com.company.inventory.fulfillment.application.FulfillmentService;
import com.company.inventory.fulfillment.domain.DispatchRecordEntity;
import com.company.inventory.fulfillment.domain.FulfillmentEntity;
import com.company.inventory.fulfillment.domain.FulfillmentStatus;
import com.company.inventory.fulfillment.domain.FulfillmentStatusHistoryEntity;
import com.company.inventory.fulfillment.domain.PackingRecordEntity;
import com.company.inventory.fulfillment.domain.PackingStatus;
import com.company.inventory.fulfillment.domain.PickingTaskEntity;
import com.company.inventory.fulfillment.domain.PickingTaskItemEntity;
import com.company.inventory.inventory.application.InventoryOperationsPort;
import com.company.inventory.inventory.application.InventoryOperationsPort.DispatchStockCommand;
import com.company.inventory.inventory.application.InventoryOperationsPort.MovementView;
import com.company.inventory.inventory.application.InventoryOperationsPort.ReservationView;
import com.company.inventory.order.application.OrderFulfillmentPort;
import com.company.inventory.order.application.OrderFulfillmentPort.OrderAllocationItemView;
import com.company.inventory.order.application.OrderFulfillmentPort.OrderForFulfillmentView;
import com.company.inventory.organization.application.WarehouseLookupPort;
import com.company.inventory.organization.application.WarehouseLookupPort.WarehouseSummary;
import com.company.inventory.tenant.application.CompanyManagementPort;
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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
class JpaFulfillmentService implements FulfillmentService {

    private static final Set<String> ELIGIBLE_ORDER_STATUSES = Set.of(
            "CONFIRMED",
            "PROCESSING",
            "PARTIALLY_DISPATCHED"
    );

    private static final Set<FulfillmentStatus> TERMINAL_OR_COMPLETED_ALLOCATION_STATUSES = Set.of(
            FulfillmentStatus.DISPATCHED,
            FulfillmentStatus.FAILED,
            FulfillmentStatus.CANCELLED
    );

    private final FulfillmentRepository fulfillmentRepository;
    private final PickingTaskRepository pickingTaskRepository;
    private final PickingTaskItemRepository pickingTaskItemRepository;
    private final PackingRecordRepository packingRecordRepository;
    private final DispatchRecordRepository dispatchRecordRepository;
    private final FulfillmentStatusHistoryRepository historyRepository;
    private final FulfillmentSupportHelper helper;
    private final CompanyManagementPort companyManagementPort;
    private final OrderFulfillmentPort orderFulfillmentPort;
    private final WarehouseLookupPort warehouseLookupPort;
    private final CatalogLookupPort catalogLookupPort;
    private final InventoryOperationsPort inventoryOperationsPort;
    private final TenantContextPort tenantContextPort;
    private final OutboxEventPublisher outboxEventPublisher;
    private final AuditEventPublisher auditEventPublisher;

    JpaFulfillmentService(
            FulfillmentRepository fulfillmentRepository,
            PickingTaskRepository pickingTaskRepository,
            PickingTaskItemRepository pickingTaskItemRepository,
            PackingRecordRepository packingRecordRepository,
            DispatchRecordRepository dispatchRecordRepository,
            FulfillmentStatusHistoryRepository historyRepository,
            FulfillmentSupportHelper helper,
            CompanyManagementPort companyManagementPort,
            OrderFulfillmentPort orderFulfillmentPort,
            WarehouseLookupPort warehouseLookupPort,
            CatalogLookupPort catalogLookupPort,
            InventoryOperationsPort inventoryOperationsPort,
            TenantContextPort tenantContextPort,
            OutboxEventPublisher outboxEventPublisher,
            AuditEventPublisher auditEventPublisher
    ) {
        this.fulfillmentRepository = fulfillmentRepository;
        this.pickingTaskRepository = pickingTaskRepository;
        this.pickingTaskItemRepository = pickingTaskItemRepository;
        this.packingRecordRepository = packingRecordRepository;
        this.dispatchRecordRepository = dispatchRecordRepository;
        this.historyRepository = historyRepository;
        this.helper = helper;
        this.companyManagementPort = companyManagementPort;
        this.orderFulfillmentPort = orderFulfillmentPort;
        this.warehouseLookupPort = warehouseLookupPort;
        this.catalogLookupPort = catalogLookupPort;
        this.inventoryOperationsPort = inventoryOperationsPort;
        this.tenantContextPort = tenantContextPort;
        this.outboxEventPublisher = outboxEventPublisher;
        this.auditEventPublisher = auditEventPublisher;
    }

    @Override
    @Transactional(readOnly = true)
    public PagedResponse<FulfillmentView> listFulfillments(
            AuthenticatedPrincipal principal,
            UUID salesOrderId,
            UUID warehouseId,
            String status,
            String search,
            Pageable pageable
    ) {
        UUID companyId = helper.requireCompanyId(principal);
        tenantContextPort.applyTransactionTenantContext(companyId);
        helper.enforceWarehouseAccess(principal, warehouseId);
        if (!principal.companyWideLocationAccess() && principal.allowedWarehouseIds().isEmpty()) {
            return PagedResponse.from(Page.empty(pageable));
        }

        FulfillmentStatus parsedStatus = helper.parseStatusFilter(status);
        String q = helper.trimToNull(search);

        Specification<FulfillmentEntity> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("companyId"), companyId));
            if (salesOrderId != null) {
                predicates.add(cb.equal(root.get("salesOrderId"), salesOrderId));
            }
            if (warehouseId != null) {
                predicates.add(cb.equal(root.get("warehouseId"), warehouseId));
            } else if (!principal.companyWideLocationAccess()) {
                predicates.add(root.get("warehouseId").in(principal.allowedWarehouseIds()));
            }
            if (parsedStatus != null) {
                predicates.add(cb.equal(root.get("status"), parsedStatus));
            }
            if (q != null) {
                String pattern = "%" + q.toLowerCase(Locale.ROOT) + "%";
                predicates.add(cb.like(cb.lower(root.get("fulfillmentNumber")), pattern));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };

        Page<FulfillmentEntity> page = fulfillmentRepository.findAll(spec, pageable);
        Map<UUID, WarehouseSummary> warehouseCache = new LinkedHashMap<>();
        Map<UUID, String> orderNumberCache = new LinkedHashMap<>();

        Page<FulfillmentView> mapped = page.map(f -> {
            WarehouseSummary wh = warehouseCache.computeIfAbsent(
                    f.getWarehouseId(),
                    id -> warehouseLookupPort.findWarehouse(companyId, id).orElse(null)
            );
            String orderNumber = orderNumberCache.computeIfAbsent(
                    f.getSalesOrderId(),
                    id -> orderFulfillmentPort.requireOrderForFulfillment(companyId, id).orderNumber()
            );
            return helper.toView(f, orderNumber, wh);
        });
        return PagedResponse.from(mapped);
    }

    @Override
    @Transactional(readOnly = true)
    public FulfillmentDetailView getFulfillment(AuthenticatedPrincipal principal, UUID fulfillmentId) {
        UUID companyId = helper.requireCompanyId(principal);
        tenantContextPort.applyTransactionTenantContext(companyId);

        FulfillmentEntity fulfillment = fulfillmentRepository.findByIdAndCompanyId(fulfillmentId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Fulfillment", fulfillmentId));
        helper.enforceWarehouseAccess(principal, fulfillment.getWarehouseId());

        return loadDetail(companyId, fulfillment);
    }

    @Override
    @Transactional(readOnly = true)
    public OrderFulfillmentProgressView getOrderFulfillmentProgress(AuthenticatedPrincipal principal, UUID orderId) {
        UUID companyId = helper.requireCompanyId(principal);
        tenantContextPort.applyTransactionTenantContext(companyId);

        OrderForFulfillmentView order = orderFulfillmentPort.requireOrderForFulfillment(companyId, orderId);
        if (!principal.companyWideLocationAccess()) {
            boolean hasAnyAccessibleWarehouse = order.items().stream()
                    .anyMatch(item -> principal.allowedWarehouseIds().contains(item.warehouseId()));
            if (!hasAnyAccessibleWarehouse) {
                throw new ForbiddenException(
                        "LOCATION_ACCESS_DENIED",
                        "You do not have access to any warehouse allocated on this order"
                );
            }
        }

        List<FulfillmentEntity> fulfillments = fulfillmentRepository
                .findAllByCompanyIdAndSalesOrderIdOrderByCreatedAtAsc(companyId, orderId);
        Map<UUID, FulfillmentEntity> fulfillmentById = new LinkedHashMap<>();
        for (FulfillmentEntity f : fulfillments) {
            fulfillmentById.put(f.getId(), f);
        }

        List<UUID> orderItemIds = order.items().stream().map(OrderAllocationItemView::orderItemId).toList();
        List<PickingTaskItemEntity> allPickingItems = orderItemIds.isEmpty()
                ? List.of()
                : pickingTaskItemRepository.findAllByCompanyIdAndOrderItemIdIn(companyId, orderItemIds);

        Map<UUID, BigDecimal> allocatedByOrderItem = new LinkedHashMap<>();
        Map<UUID, BigDecimal> pickedByOrderItem = new LinkedHashMap<>();
        Map<UUID, BigDecimal> packedByOrderItem = new LinkedHashMap<>();

        for (PickingTaskItemEntity pti : allPickingItems) {
            FulfillmentEntity parent = fulfillmentById.get(pti.getFulfillmentId());
            if (parent == null
                    || parent.getStatus() == FulfillmentStatus.FAILED
                    || parent.getStatus() == FulfillmentStatus.CANCELLED) {
                continue;
            }
            if (parent.getStatus() != FulfillmentStatus.DISPATCHED) {
                BigDecimal activeAlloc = (parent.getStatus() == FulfillmentStatus.PENDING
                        || parent.getStatus() == FulfillmentStatus.PICKING)
                        ? pti.getRequestedQuantity()
                        : pti.getPickedQuantity();
                allocatedByOrderItem.merge(pti.getOrderItemId(), activeAlloc, BigDecimal::add);
            }
            pickedByOrderItem.merge(pti.getOrderItemId(), pti.getPickedQuantity(), BigDecimal::add);
            packedByOrderItem.merge(pti.getOrderItemId(), pti.getPackedQuantity(), BigDecimal::add);
        }

        BigDecimal totalOrdered = BigDecimal.ZERO;
        BigDecimal totalPicked = BigDecimal.ZERO;
        BigDecimal totalPacked = BigDecimal.ZERO;
        BigDecimal totalDispatched = BigDecimal.ZERO;
        BigDecimal totalRemaining = BigDecimal.ZERO;

        List<OrderItemFulfillmentProgressView> itemProgress = new ArrayList<>(order.items().size());
        for (OrderAllocationItemView item : order.items()) {
            BigDecimal allocated = MoneyConstants.normalizeStorageAmount(
                    allocatedByOrderItem.getOrDefault(item.orderItemId(), BigDecimal.ZERO)
            );
            BigDecimal picked = MoneyConstants.normalizeStorageAmount(
                    pickedByOrderItem.getOrDefault(item.orderItemId(), BigDecimal.ZERO)
            );
            BigDecimal packed = MoneyConstants.normalizeStorageAmount(
                    packedByOrderItem.getOrDefault(item.orderItemId(), BigDecimal.ZERO)
            );
            BigDecimal dispatched = MoneyConstants.normalizeStorageAmount(item.dispatchedQuantity());
            BigDecimal remaining = MoneyConstants.normalizeStorageAmount(item.remainingDispatchableQuantity());

            totalOrdered = MoneyConstants.normalizeStorageAmount(totalOrdered.add(item.orderedQuantity()));
            totalPicked = MoneyConstants.normalizeStorageAmount(totalPicked.add(picked));
            totalPacked = MoneyConstants.normalizeStorageAmount(totalPacked.add(packed));
            totalDispatched = MoneyConstants.normalizeStorageAmount(totalDispatched.add(dispatched));
            totalRemaining = MoneyConstants.normalizeStorageAmount(totalRemaining.add(remaining));

            itemProgress.add(new OrderItemFulfillmentProgressView(
                    item.orderItemId(),
                    item.productVariantId(),
                    item.warehouseId(),
                    item.skuSnapshot(),
                    item.productNameSnapshot(),
                    item.variantNameSnapshot(),
                    item.orderedQuantity(),
                    allocated,
                    picked,
                    packed,
                    dispatched,
                    remaining
            ));
        }

        Map<UUID, WarehouseSummary> warehouseCache = new LinkedHashMap<>();
        List<FulfillmentView> fulfillmentViews = fulfillments.stream()
                .filter(f -> principal.companyWideLocationAccess()
                        || principal.allowedWarehouseIds().contains(f.getWarehouseId()))
                .map(f -> helper.toView(
                        f,
                        order.orderNumber(),
                        warehouseCache.computeIfAbsent(
                                f.getWarehouseId(),
                                id -> warehouseLookupPort.findWarehouse(companyId, id).orElse(null)
                        )
                ))
                .toList();

        return new OrderFulfillmentProgressView(
                order.orderId(),
                order.orderNumber(),
                order.status(),
                order.reservationId(),
                totalOrdered,
                totalPicked,
                totalPacked,
                totalDispatched,
                totalRemaining,
                itemProgress,
                fulfillmentViews
        );
    }

    @Override
    @Transactional
    public FulfillmentDetailView createFulfillment(
            AuthenticatedPrincipal principal,
            CreateFulfillmentCommand command,
            String ipAddress
    ) {
        UUID companyId = helper.requireCompanyId(principal);
        companyManagementPort.requireActiveCompany(companyId);
        tenantContextPort.applyTransactionTenantContext(companyId);

        helper.enforceWarehouseAccess(principal, command.warehouseId());
        WarehouseSummary warehouse = warehouseLookupPort.requireActiveWarehouse(companyId, command.warehouseId());
        OrderForFulfillmentView order = orderFulfillmentPort.requireOrderForFulfillment(companyId, command.salesOrderId());

        if (!ELIGIBLE_ORDER_STATUSES.contains(order.status())) {
            throw new BusinessRuleException(
                    "ORDER_NOT_ELIGIBLE_FOR_FULFILLMENT",
                    "Only CONFIRMED, PROCESSING, or PARTIALLY_DISPATCHED orders can enter fulfillment, current status: " + order.status()
            );
        }

        Instant now = Instant.now();
        validateActiveReservation(companyId, order, now);

        String fulfillmentNumber = helper.trimToNull(command.fulfillmentNumber());
        if (fulfillmentNumber == null) {
            fulfillmentNumber = helper.generateNumber("FUL");
        } else if (fulfillmentRepository.existsByCompanyIdAndFulfillmentNumberIgnoreCase(companyId, fulfillmentNumber)) {
            throw new ConflictException(
                    "DUPLICATE_FULFILLMENT_NUMBER",
                    "Fulfillment number already exists: " + fulfillmentNumber
            );
        }

        Map<UUID, OrderAllocationItemView> orderItemsInWarehouse = new LinkedHashMap<>();
        for (OrderAllocationItemView item : order.items()) {
            if (item.warehouseId().equals(command.warehouseId())) {
                orderItemsInWarehouse.put(item.orderItemId(), item);
            }
        }
        if (orderItemsInWarehouse.isEmpty()) {
            throw new BusinessRuleException(
                    "NO_ORDER_ITEMS_IN_WAREHOUSE",
                    "Order " + order.orderNumber() + " has no items allocated to warehouse " + warehouse.warehouseCode()
            );
        }

        Map<UUID, BigDecimal> remainingAllocatableByItemId = computeRemainingAllocatable(
                companyId,
                order.orderId(),
                orderItemsInWarehouse
        );

        List<PlannedAllocationLine> plannedLines = buildPlannedAllocationLines(
                command,
                orderItemsInWarehouse,
                remainingAllocatableByItemId
        );

        FulfillmentEntity fulfillment = fulfillmentRepository.save(new FulfillmentEntity(
                companyId,
                fulfillmentNumber,
                order.orderId(),
                warehouse.warehouseId(),
                order.reservationId(),
                command.assignedToUserId(),
                principal.principalId(),
                helper.trimToNull(command.notes())
        ));

        PickingTaskEntity pickingTask = pickingTaskRepository.save(new PickingTaskEntity(
                companyId,
                fulfillment.getId(),
                command.assignedToUserId(),
                helper.trimToNull(command.notes())
        ));

        List<PickingTaskItemEntity> savedItems = new ArrayList<>(plannedLines.size());
        for (PlannedAllocationLine line : plannedLines) {
            savedItems.add(pickingTaskItemRepository.save(new PickingTaskItemEntity(
                    companyId,
                    pickingTask.getId(),
                    fulfillment.getId(),
                    line.orderItem().orderItemId(),
                    line.orderItem().productVariantId(),
                    line.orderItem().skuSnapshot(),
                    line.binLocation(),
                    line.quantity()
            )));
        }

        orderFulfillmentPort.markOrderProcessing(
                companyId,
                order.orderId(),
                "Fulfillment " + fulfillment.getFulfillmentNumber() + " created",
                principal.principalId(),
                principal.actorType(),
                now
        );

        helper.recordStatusHistory(
                companyId,
                fulfillment.getId(),
                null,
                FulfillmentStatus.PENDING,
                "Fulfillment created for warehouse " + warehouse.warehouseCode(),
                principal.principalId(),
                principal.actorType(),
                now
        );

        outboxEventPublisher.publish(new OutboxEventRequest(
                companyId,
                "Fulfillment",
                fulfillment.getId(),
                "FULFILLMENT_CREATED",
                Map.of(
                        "fulfillmentId", fulfillment.getId(),
                        "fulfillmentNumber", fulfillment.getFulfillmentNumber(),
                        "salesOrderId", order.orderId(),
                        "warehouseId", warehouse.warehouseId()
                )
        ));
        auditEventPublisher.record(AuditEventRequest.success(
                companyId,
                principal.principalId(),
                principal.actorType(),
                "FULFILLMENT_CREATED",
                "Fulfillment",
                fulfillment.getId(),
                null,
                Map.of(
                        "fulfillmentNumber", fulfillment.getFulfillmentNumber(),
                        "salesOrderId", order.orderId(),
                        "warehouseId", warehouse.warehouseId()
                ),
                ipAddress
        ));

        List<FulfillmentStatusHistoryEntity> history = historyRepository
                .findAllByCompanyIdAndFulfillmentIdOrderByOccurredAtAsc(companyId, fulfillment.getId());
        return helper.toDetailView(
                fulfillment, order.orderNumber(), warehouse, pickingTask, savedItems, List.of(), null, history
        );
    }

    @Override
    @Transactional
    public FulfillmentDetailView startPicking(
            AuthenticatedPrincipal principal,
            UUID fulfillmentId,
            StartPickingCommand command,
            String ipAddress
    ) {
        UUID companyId = helper.requireCompanyId(principal);
        companyManagementPort.requireActiveCompany(companyId);
        tenantContextPort.applyTransactionTenantContext(companyId);

        FulfillmentEntity fulfillment = fulfillmentRepository.findByIdAndCompanyIdForUpdate(fulfillmentId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Fulfillment", fulfillmentId));
        helper.enforceWarehouseAccess(principal, fulfillment.getWarehouseId());

        OrderForFulfillmentView order = orderFulfillmentPort.requireOrderForFulfillment(companyId, fulfillment.getSalesOrderId());
        ensureOrderNotCancelledOrExpired(order);

        Instant now = Instant.now();
        UUID assignedTo = command != null ? command.assignedToUserId() : null;
        String notes = command != null ? helper.trimToNull(command.notes()) : null;

        FulfillmentStatus previousStatus = fulfillment.startPicking(assignedTo);
        PickingTaskEntity task = pickingTaskRepository.findByCompanyIdAndFulfillmentId(companyId, fulfillmentId)
                .orElseThrow(() -> new ResourceNotFoundException("PickingTask", fulfillmentId));
        task.start(principal.principalId(), assignedTo, now, notes);

        fulfillmentRepository.save(fulfillment);
        pickingTaskRepository.save(task);

        helper.recordStatusHistory(
                companyId,
                fulfillment.getId(),
                previousStatus,
                fulfillment.getStatus(),
                notes != null ? notes : "Picking started",
                principal.principalId(),
                principal.actorType(),
                now
        );
        outboxEventPublisher.publish(new OutboxEventRequest(
                companyId, "Fulfillment", fulfillment.getId(), "FULFILLMENT_PICKING_STARTED",
                Map.of("fulfillmentId", fulfillment.getId(), "fulfillmentNumber", fulfillment.getFulfillmentNumber())
        ));
        auditEventPublisher.record(AuditEventRequest.success(
                companyId, principal.principalId(), principal.actorType(),
                "FULFILLMENT_PICKING_STARTED", "Fulfillment", fulfillment.getId(),
                null, Map.of("fulfillmentNumber", fulfillment.getFulfillmentNumber()), ipAddress
        ));

        return loadDetail(companyId, fulfillment);
    }

    @Override
    @Transactional
    public FulfillmentDetailView completePicking(
            AuthenticatedPrincipal principal,
            UUID fulfillmentId,
            CompletePickingCommand command,
            String ipAddress
    ) {
        UUID companyId = helper.requireCompanyId(principal);
        companyManagementPort.requireActiveCompany(companyId);
        tenantContextPort.applyTransactionTenantContext(companyId);

        FulfillmentEntity fulfillment = fulfillmentRepository.findByIdAndCompanyIdForUpdate(fulfillmentId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Fulfillment", fulfillmentId));
        helper.enforceWarehouseAccess(principal, fulfillment.getWarehouseId());

        if (fulfillment.getStatus() != FulfillmentStatus.PICKING) {
            throw new BusinessRuleException(
                    "INVALID_FULFILLMENT_STATE",
                    "Picking can only be completed when fulfillment is PICKING, current status: " + fulfillment.getStatus()
            );
        }

        OrderForFulfillmentView order = orderFulfillmentPort.requireOrderForFulfillment(companyId, fulfillment.getSalesOrderId());
        ensureOrderNotCancelledOrExpired(order);

        PickingTaskEntity task = pickingTaskRepository.findByCompanyIdAndFulfillmentId(companyId, fulfillmentId)
                .orElseThrow(() -> new ResourceNotFoundException("PickingTask", fulfillmentId));
        List<PickingTaskItemEntity> taskItems = pickingTaskItemRepository
                .findAllByCompanyIdAndFulfillmentIdOrderByCreatedAtAsc(companyId, fulfillmentId);

        Map<UUID, PickingTaskItemEntity> byTaskItemId = new LinkedHashMap<>();
        Map<UUID, PickingTaskItemEntity> byOrderItemId = new LinkedHashMap<>();
        for (PickingTaskItemEntity item : taskItems) {
            byTaskItemId.put(item.getId(), item);
            byOrderItemId.put(item.getOrderItemId(), item);
        }

        if (command == null || command.items() == null || command.items().isEmpty()) {
            throw new BusinessRuleException("PICKING_ITEMS_REQUIRED", "Picking results for task items are required");
        }

        Set<UUID> handledTaskItemIds = new LinkedHashSet<>();
        boolean hasPickedAny = false;
        boolean hasShortageAny = false;

        for (CompletePickingItemCommand line : command.items()) {
            PickingTaskItemEntity target = resolvePickingItemTarget(line, byTaskItemId, byOrderItemId);
            if (!handledTaskItemIds.add(target.getId())) {
                throw new BusinessRuleException("DUPLICATE_PICKING_ITEM", "Duplicate picking item entry: " + target.getId());
            }

            BigDecimal pickedQty = MoneyConstants.normalizeStorageAmount(
                    line.pickedQuantity() != null ? line.pickedQuantity() : BigDecimal.ZERO
            );
            BigDecimal shortageQty = MoneyConstants.normalizeStorageAmount(
                    line.shortageQuantity() != null ? line.shortageQuantity() : BigDecimal.ZERO
            );
            List<String> serials = helper.normalizeSerials(line.pickedSerials());

            UUID resolvedBatchId = line.pickedBatchId();
            String resolvedBatchNumber = helper.trimToNull(line.pickedBatchNumber());
            if (resolvedBatchId == null && resolvedBatchNumber != null) {
                resolvedBatchId = inventoryOperationsPort.findBatchIdByNumber(
                        companyId,
                        fulfillment.getWarehouseId(),
                        target.getProductVariantId(),
                        resolvedBatchNumber
                ).orElseThrow(() -> new BusinessRuleException(
                        "BATCH_NOT_FOUND",
                        "Batch '" + resolvedBatchNumber + "' not found in warehouse for variant " + target.getSkuSnapshot()
                ));
            }

            TrackingConfigurationSummary tracking = catalogLookupPort.requireTrackingConfiguration(
                    companyId,
                    target.getProductVariantId()
            );
            validatePickedTracking(tracking, pickedQty, resolvedBatchId, serials);

            target.recordPick(
                    pickedQty,
                    shortageQty,
                    resolvedBatchId,
                    resolvedBatchNumber,
                    helper.serializeSerials(serials),
                    helper.trimToNull(line.discrepancyReason()),
                    helper.trimToNull(line.binLocation())
            );
            if (pickedQty.compareTo(BigDecimal.ZERO) > 0) {
                hasPickedAny = true;
            }
            if (shortageQty.compareTo(BigDecimal.ZERO) > 0 || pickedQty.compareTo(target.getRequestedQuantity()) < 0) {
                hasShortageAny = true;
            }
        }

        if (handledTaskItemIds.size() != taskItems.size()) {
            throw new BusinessRuleException(
                    "INCOMPLETE_PICKING_ITEMS",
                    "All picking task items (" + taskItems.size() + ") must be submitted when completing picking"
            );
        }

        Instant now = Instant.now();
        pickingTaskItemRepository.saveAll(taskItems);
        task.complete(
                hasPickedAny,
                hasShortageAny,
                principal.principalId(),
                command.verifiedByUserId(),
                now,
                helper.trimToNull(command.notes())
        );
        pickingTaskRepository.save(task);

        String failureReason = hasPickedAny ? null : "No stock could be picked for fulfillment";
        FulfillmentStatus previousStatus = fulfillment.completePicking(hasPickedAny, failureReason, now);
        fulfillmentRepository.save(fulfillment);

        helper.recordStatusHistory(
                companyId,
                fulfillment.getId(),
                previousStatus,
                fulfillment.getStatus(),
                hasShortageAny ? "Picking completed with discrepancies/shortages" : "Picking completed",
                principal.principalId(),
                principal.actorType(),
                now
        );
        outboxEventPublisher.publish(new OutboxEventRequest(
                companyId, "Fulfillment", fulfillment.getId(), "FULFILLMENT_PICKING_COMPLETED",
                Map.of(
                        "fulfillmentId", fulfillment.getId(),
                        "status", fulfillment.getStatus().name(),
                        "hasShortage", hasShortageAny
                )
        ));
        auditEventPublisher.record(AuditEventRequest.success(
                companyId, principal.principalId(), principal.actorType(),
                "FULFILLMENT_PICKING_COMPLETED", "Fulfillment", fulfillment.getId(),
                null, Map.of("status", fulfillment.getStatus().name(), "hasShortage", hasShortageAny), ipAddress
        ));

        return loadDetail(companyId, fulfillment);
    }

    @Override
    @Transactional
    public FulfillmentDetailView packFulfillment(
            AuthenticatedPrincipal principal,
            UUID fulfillmentId,
            PackFulfillmentCommand command,
            String ipAddress
    ) {
        UUID companyId = helper.requireCompanyId(principal);
        companyManagementPort.requireActiveCompany(companyId);
        tenantContextPort.applyTransactionTenantContext(companyId);

        FulfillmentEntity fulfillment = fulfillmentRepository.findByIdAndCompanyIdForUpdate(fulfillmentId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Fulfillment", fulfillmentId));
        helper.enforceWarehouseAccess(principal, fulfillment.getWarehouseId());

        if (fulfillment.getStatus() != FulfillmentStatus.PICKED
                && fulfillment.getStatus() != FulfillmentStatus.PACKING) {
            throw new BusinessRuleException(
                    "INVALID_FULFILLMENT_STATE",
                    "Packing requires fulfillment to be PICKED or PACKING, current status: " + fulfillment.getStatus()
            );
        }

        OrderForFulfillmentView order = orderFulfillmentPort.requireOrderForFulfillment(companyId, fulfillment.getSalesOrderId());
        ensureOrderNotCancelledOrExpired(order);

        List<PickingTaskItemEntity> taskItems = pickingTaskItemRepository
                .findAllByCompanyIdAndFulfillmentIdOrderByCreatedAtAsc(companyId, fulfillmentId);
        Map<UUID, PickingTaskItemEntity> itemMap = new LinkedHashMap<>();
        for (PickingTaskItemEntity item : taskItems) {
            itemMap.put(item.getId(), item);
        }

        if (command != null && command.items() != null && !command.items().isEmpty()) {
            Set<UUID> seen = new LinkedHashSet<>();
            for (PackItemCommand line : command.items()) {
                PickingTaskItemEntity item = itemMap.get(line.pickingTaskItemId());
                if (item == null) {
                    throw new ResourceNotFoundException("PickingTaskItem", line.pickingTaskItemId());
                }
                if (!seen.add(item.getId())) {
                    throw new BusinessRuleException("DUPLICATE_PACK_ITEM", "Duplicate packing item: " + item.getId());
                }
                item.recordPack(MoneyConstants.normalizeStorageAmount(line.packedQuantity()));
            }
        } else {
            for (PickingTaskItemEntity item : taskItems) {
                item.recordPack(item.getPickedQuantity());
            }
        }

        BigDecimal totalPicked = BigDecimal.ZERO;
        BigDecimal totalPacked = BigDecimal.ZERO;
        for (PickingTaskItemEntity item : taskItems) {
            totalPicked = totalPicked.add(item.getPickedQuantity());
            totalPacked = totalPacked.add(item.getPackedQuantity());
        }

        boolean completedPacking = command == null || command.completed() == null || Boolean.TRUE.equals(command.completed());
        if (completedPacking && totalPacked.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessRuleException("NO_PACKED_ITEMS", "At least one unit must be packed to complete packing");
        }

        String discrepancyNotes = command != null ? helper.trimToNull(command.discrepancyNotes()) : null;
        PackingStatus recordStatus;
        if (!completedPacking) {
            recordStatus = PackingStatus.PACKING;
        } else if (discrepancyNotes != null || totalPacked.compareTo(totalPicked) < 0) {
            recordStatus = PackingStatus.DISCREPANCY;
        } else {
            recordStatus = PackingStatus.PACKED;
        }

        List<PackingRecordEntity> existingPackages = packingRecordRepository
                .findAllByCompanyIdAndFulfillmentIdOrderByPackedAtAsc(companyId, fulfillmentId);
        String packageRef = command != null && helper.trimToNull(command.packageReference()) != null
                ? command.packageReference().trim()
                : "PKG-" + (existingPackages.size() + 1);

        Instant now = Instant.now();
        pickingTaskItemRepository.saveAll(taskItems);
        packingRecordRepository.save(new PackingRecordEntity(
                companyId,
                fulfillment.getId(),
                packageRef,
                command != null ? helper.trimToNull(command.packageDescription()) : null,
                command != null ? command.packageWeight() : null,
                command != null ? helper.trimToNull(command.weightUnit()) : null,
                recordStatus,
                principal.principalId(),
                command != null ? command.verifiedByUserId() : null,
                now,
                discrepancyNotes
        ));

        FulfillmentStatus previousStatus = fulfillment.recordPacking(completedPacking, discrepancyNotes);
        fulfillmentRepository.save(fulfillment);

        helper.recordStatusHistory(
                companyId,
                fulfillment.getId(),
                previousStatus,
                fulfillment.getStatus(),
                discrepancyNotes != null ? discrepancyNotes : "Packing recorded (" + packageRef + ")",
                principal.principalId(),
                principal.actorType(),
                now
        );
        outboxEventPublisher.publish(new OutboxEventRequest(
                companyId, "Fulfillment", fulfillment.getId(), "FULFILLMENT_PACKED",
                Map.of("fulfillmentId", fulfillment.getId(),
                        "fulfillmentNumber", fulfillment.getFulfillmentNumber(),
                        "status", fulfillment.getStatus().name(), "packageReference", packageRef)
        ));
        auditEventPublisher.record(AuditEventRequest.success(
                companyId, principal.principalId(), principal.actorType(),
                "FULFILLMENT_PACKED", "Fulfillment", fulfillment.getId(),
                null, Map.of("status", fulfillment.getStatus().name(), "packageReference", packageRef), ipAddress
        ));

        return loadDetail(companyId, fulfillment);
    }

    @Override
    @Transactional
    public FulfillmentDetailView prepareDispatch(
            AuthenticatedPrincipal principal,
            UUID fulfillmentId,
            PrepareDispatchCommand command,
            String ipAddress
    ) {
        UUID companyId = helper.requireCompanyId(principal);
        companyManagementPort.requireActiveCompany(companyId);
        tenantContextPort.applyTransactionTenantContext(companyId);

        FulfillmentEntity fulfillment = fulfillmentRepository.findByIdAndCompanyIdForUpdate(fulfillmentId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Fulfillment", fulfillmentId));
        helper.enforceWarehouseAccess(principal, fulfillment.getWarehouseId());

        OrderForFulfillmentView order = orderFulfillmentPort.requireOrderForFulfillment(companyId, fulfillment.getSalesOrderId());
        ensureOrderNotCancelledOrExpired(order);

        Instant now = Instant.now();
        validateActiveReservation(companyId, order, now);

        List<PickingTaskItemEntity> taskItems = pickingTaskItemRepository
                .findAllByCompanyIdAndFulfillmentIdOrderByCreatedAtAsc(companyId, fulfillmentId);
        BigDecimal totalPacked = taskItems.stream()
                .map(PickingTaskItemEntity::getPackedQuantity)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        if (totalPacked.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessRuleException("NO_PACKED_ITEMS", "Cannot prepare dispatch without packed quantities");
        }

        FulfillmentStatus previousStatus = fulfillment.markReadyForDispatch(principal.principalId(), now);
        fulfillmentRepository.save(fulfillment);

        String notes = command != null ? helper.trimToNull(command.notes()) : null;
        helper.recordStatusHistory(
                companyId,
                fulfillment.getId(),
                previousStatus,
                fulfillment.getStatus(),
                notes != null ? notes : "Fulfillment marked ready for dispatch",
                principal.principalId(),
                principal.actorType(),
                now
        );
        auditEventPublisher.record(AuditEventRequest.success(
                companyId, principal.principalId(), principal.actorType(),
                "FULFILLMENT_READY_FOR_DISPATCH", "Fulfillment", fulfillment.getId(),
                null, Map.of("fulfillmentNumber", fulfillment.getFulfillmentNumber()), ipAddress
        ));

        return loadDetail(companyId, fulfillment);
    }

    @Override
    @Transactional
    public FulfillmentDetailView dispatchFulfillment(
            AuthenticatedPrincipal principal,
            UUID fulfillmentId,
            DispatchFulfillmentCommand command,
            String ipAddress
    ) {
        UUID companyId = helper.requireCompanyId(principal);
        companyManagementPort.requireActiveCompany(companyId);
        tenantContextPort.applyTransactionTenantContext(companyId);

        FulfillmentEntity fulfillment = fulfillmentRepository.findByIdAndCompanyIdForUpdate(fulfillmentId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Fulfillment", fulfillmentId));
        helper.enforceWarehouseAccess(principal, fulfillment.getWarehouseId());

        if (fulfillment.getStatus() == FulfillmentStatus.DISPATCHED
                || dispatchRecordRepository.findByCompanyIdAndFulfillmentId(companyId, fulfillmentId).isPresent()) {
            throw new ConflictException(
                    "ALREADY_DISPATCHED",
                    "Fulfillment " + fulfillment.getFulfillmentNumber() + " has already been dispatched"
            );
        }

        warehouseLookupPort.requireActiveWarehouse(companyId, fulfillment.getWarehouseId());
        OrderForFulfillmentView order = orderFulfillmentPort.requireOrderForFulfillment(companyId, fulfillment.getSalesOrderId());
        if (!ELIGIBLE_ORDER_STATUSES.contains(order.status())) {
            throw new BusinessRuleException(
                    "ORDER_NOT_ELIGIBLE_FOR_DISPATCH",
                    "Order " + order.orderNumber() + " is not eligible for dispatch in status: " + order.status()
            );
        }

        Instant now = Instant.now();
        validateActiveReservation(companyId, order, now);

        String dispatchNumber = command != null ? helper.trimToNull(command.dispatchNumber()) : null;
        if (dispatchNumber == null) {
            dispatchNumber = helper.generateNumber("DSP");
        } else if (dispatchRecordRepository.existsByCompanyIdAndDispatchNumberIgnoreCase(companyId, dispatchNumber)) {
            throw new ConflictException(
                    "DUPLICATE_DISPATCH_NUMBER",
                    "Dispatch number already exists: " + dispatchNumber
            );
        }

        FulfillmentStatus previousStatus = fulfillment.dispatch(now);
        List<PickingTaskItemEntity> taskItems = pickingTaskItemRepository
                .findAllByCompanyIdAndFulfillmentIdOrderByCreatedAtAsc(companyId, fulfillmentId);

        String notes = command != null ? helper.trimToNull(command.notes()) : null;
        String dispatchReason = "Order fulfillment dispatch " + fulfillment.getFulfillmentNumber()
                + (notes != null ? ": " + notes : "");

        BigDecimal totalDispatched = BigDecimal.ZERO;
        Map<UUID, BigDecimal> dispatchedByOrderItemId = new LinkedHashMap<>();

        for (PickingTaskItemEntity item : taskItems) {
            if (item.getPackedQuantity().compareTo(BigDecimal.ZERO) <= 0) {
                continue;
            }
            List<String> serials = helper.parseSerials(item.getPickedSerialsJson());
            MovementView movement = inventoryOperationsPort.dispatchStock(new DispatchStockCommand(
                    companyId,
                    fulfillment.getWarehouseId(),
                    item.getProductVariantId(),
                    fulfillment.getReservationId(),
                    item.getPickedBatchId(),
                    item.getPackedQuantity(),
                    serials,
                    "SALES_ORDER",
                    order.orderId(),
                    order.orderNumber(),
                    dispatchReason,
                    principal.principalId(),
                    principal.actorType(),
                    ipAddress
            ));
            item.recordDispatched(item.getPackedQuantity(), movement.id());
            totalDispatched = MoneyConstants.normalizeStorageAmount(totalDispatched.add(item.getPackedQuantity()));
            dispatchedByOrderItemId.merge(item.getOrderItemId(), item.getPackedQuantity(), BigDecimal::add);
        }

        if (totalDispatched.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessRuleException("NO_DISPATCHABLE_QUANTITY", "Fulfillment has zero packed quantity to dispatch");
        }

        pickingTaskItemRepository.saveAll(taskItems);
        fulfillmentRepository.save(fulfillment);
        DispatchRecordEntity dispatchRecord = dispatchRecordRepository.save(new DispatchRecordEntity(
                companyId,
                fulfillment.getId(),
                dispatchNumber,
                now,
                principal.principalId(),
                totalDispatched,
                command != null ? helper.trimToNull(command.carrierReference()) : null,
                notes
        ));

        String updatedOrderStatus = orderFulfillmentPort.applyDispatchProgress(
                companyId,
                order.orderId(),
                dispatchedByOrderItemId,
                "Dispatched via fulfillment " + fulfillment.getFulfillmentNumber() + " (" + dispatchRecord.getDispatchNumber() + ")",
                principal.principalId(),
                principal.actorType(),
                now
        );

        helper.recordStatusHistory(
                companyId,
                fulfillment.getId(),
                previousStatus,
                FulfillmentStatus.DISPATCHED,
                dispatchReason,
                principal.principalId(),
                principal.actorType(),
                now
        );

        outboxEventPublisher.publish(new OutboxEventRequest(
                companyId,
                "Fulfillment",
                fulfillment.getId(),
                "FULFILLMENT_DISPATCHED",
                Map.of(
                        "fulfillmentId", fulfillment.getId(),
                        "fulfillmentNumber", fulfillment.getFulfillmentNumber(),
                        "dispatchNumber", dispatchRecord.getDispatchNumber(),
                        "salesOrderId", order.orderId(),
                        "orderStatus", updatedOrderStatus,
                        "totalDispatchedQuantity", totalDispatched
                )
        ));
        auditEventPublisher.record(AuditEventRequest.success(
                companyId,
                principal.principalId(),
                principal.actorType(),
                "FULFILLMENT_DISPATCHED",
                "Fulfillment",
                fulfillment.getId(),
                null,
                Map.of(
                        "fulfillmentNumber", fulfillment.getFulfillmentNumber(),
                        "dispatchNumber", dispatchRecord.getDispatchNumber(),
                        "orderStatus", updatedOrderStatus,
                        "totalDispatchedQuantity", totalDispatched
                ),
                ipAddress
        ));

        return loadDetail(companyId, fulfillment);
    }

    @Override
    @Transactional
    public FulfillmentDetailView failFulfillment(
            AuthenticatedPrincipal principal,
            UUID fulfillmentId,
            String reason,
            String ipAddress
    ) {
        return transitionExceptionState(principal, fulfillmentId, true, reason, ipAddress);
    }

    @Override
    @Transactional
    public FulfillmentDetailView cancelFulfillment(
            AuthenticatedPrincipal principal,
            UUID fulfillmentId,
            String reason,
            String ipAddress
    ) {
        return transitionExceptionState(principal, fulfillmentId, false, reason, ipAddress);
    }

    private FulfillmentDetailView transitionExceptionState(
            AuthenticatedPrincipal principal,
            UUID fulfillmentId,
            boolean failed,
            String reason,
            String ipAddress
    ) {
        UUID companyId = helper.requireCompanyId(principal);
        companyManagementPort.requireActiveCompany(companyId);
        tenantContextPort.applyTransactionTenantContext(companyId);

        String trimmedReason = helper.trimToNull(reason);
        if (trimmedReason == null) {
            throw new BusinessRuleException(
                    "REASON_REQUIRED",
                    (failed ? "Failure" : "Cancellation") + " reason is required"
            );
        }

        FulfillmentEntity fulfillment = fulfillmentRepository.findByIdAndCompanyIdForUpdate(fulfillmentId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Fulfillment", fulfillmentId));
        helper.enforceWarehouseAccess(principal, fulfillment.getWarehouseId());

        Instant now = Instant.now();
        FulfillmentStatus previousStatus = failed
                ? fulfillment.fail(trimmedReason, now)
                : fulfillment.cancel(trimmedReason, now);
        fulfillmentRepository.save(fulfillment);

        pickingTaskRepository.findByCompanyIdAndFulfillmentId(companyId, fulfillmentId).ifPresent(task -> {
            if (failed) {
                task.fail(trimmedReason);
            } else {
                task.cancel(trimmedReason);
            }
            pickingTaskRepository.save(task);
        });
        List<PickingTaskItemEntity> items = pickingTaskItemRepository
                .findAllByCompanyIdAndFulfillmentIdOrderByCreatedAtAsc(companyId, fulfillmentId);
        for (PickingTaskItemEntity item : items) {
            if (failed) {
                item.markFailed();
            } else {
                item.markCancelled();
            }
        }
        pickingTaskItemRepository.saveAll(items);

        helper.recordStatusHistory(
                companyId,
                fulfillment.getId(),
                previousStatus,
                fulfillment.getStatus(),
                trimmedReason,
                principal.principalId(),
                principal.actorType(),
                now
        );

        String eventType = failed ? "FULFILLMENT_FAILED" : "FULFILLMENT_CANCELLED";
        outboxEventPublisher.publish(new OutboxEventRequest(
                companyId, "Fulfillment", fulfillment.getId(), eventType,
                Map.of("fulfillmentId", fulfillment.getId(), "reason", trimmedReason)
        ));
        auditEventPublisher.record(AuditEventRequest.success(
                companyId, principal.principalId(), principal.actorType(),
                eventType, "Fulfillment", fulfillment.getId(),
                null, Map.of("reason", trimmedReason), ipAddress
        ));

        return loadDetail(companyId, fulfillment);
    }

    private void validateActiveReservation(UUID companyId, OrderForFulfillmentView order, Instant now) {
        if (order.reservationId() == null) {
            throw new BusinessRuleException(
                    "ORDER_RESERVATION_MISSING",
                    "Order " + order.orderNumber() + " does not have an active inventory reservation"
            );
        }
        ReservationView reservation = inventoryOperationsPort.findReservation(companyId, order.reservationId())
                .orElseThrow(() -> new ResourceNotFoundException("StockReservation", order.reservationId()));
        if (!"ACTIVE".equals(reservation.status()) && !"PARTIALLY_FULFILLED".equals(reservation.status())) {
            throw new BusinessRuleException(
                    "RESERVATION_NOT_ACTIVE",
                    "Order reservation " + reservation.reservationReference() + " is not active, status: " + reservation.status()
            );
        }
        if (reservation.expiresAt() != null && reservation.expiresAt().isBefore(now)) {
            throw new BusinessRuleException(
                    "RESERVATION_EXPIRED",
                    "Order reservation " + reservation.reservationReference() + " has expired"
            );
        }
    }

    private void ensureOrderNotCancelledOrExpired(OrderForFulfillmentView order) {
        if (!ELIGIBLE_ORDER_STATUSES.contains(order.status())) {
            throw new BusinessRuleException(
                    "ORDER_NOT_ELIGIBLE_FOR_FULFILLMENT",
                    "Order " + order.orderNumber() + " is no longer eligible for fulfillment, status: " + order.status()
            );
        }
    }

    private Map<UUID, BigDecimal> computeRemainingAllocatable(
            UUID companyId,
            UUID orderId,
            Map<UUID, OrderAllocationItemView> orderItemsInWarehouse
    ) {
        List<FulfillmentEntity> existingFulfillments = fulfillmentRepository
                .findAllByCompanyIdAndSalesOrderIdOrderByCreatedAtAsc(companyId, orderId);
        Map<UUID, FulfillmentStatus> statusByFulfillment = new LinkedHashMap<>();
        for (FulfillmentEntity f : existingFulfillments) {
            statusByFulfillment.put(f.getId(), f.getStatus());
        }

        List<PickingTaskItemEntity> existingItems = pickingTaskItemRepository
                .findAllByCompanyIdAndOrderItemIdIn(companyId, orderItemsInWarehouse.keySet());
        Map<UUID, BigDecimal> activeCommittedByOrderItem = new LinkedHashMap<>();
        for (PickingTaskItemEntity pti : existingItems) {
            FulfillmentStatus parentStatus = statusByFulfillment.get(pti.getFulfillmentId());
            if (parentStatus == null || TERMINAL_OR_COMPLETED_ALLOCATION_STATUSES.contains(parentStatus)) {
                continue;
            }
            BigDecimal committed = (parentStatus == FulfillmentStatus.PENDING
                    || parentStatus == FulfillmentStatus.PICKING)
                    ? pti.getRequestedQuantity()
                    : pti.getPickedQuantity();
            activeCommittedByOrderItem.merge(pti.getOrderItemId(), committed, BigDecimal::add);
        }

        Map<UUID, BigDecimal> remaining = new LinkedHashMap<>();
        for (OrderAllocationItemView item : orderItemsInWarehouse.values()) {
            BigDecimal active = activeCommittedByOrderItem.getOrDefault(item.orderItemId(), BigDecimal.ZERO);
            BigDecimal left = MoneyConstants.normalizeStorageAmount(
                    item.remainingDispatchableQuantity().subtract(active)
            );
            remaining.put(item.orderItemId(), left);
        }
        return remaining;
    }

    private List<PlannedAllocationLine> buildPlannedAllocationLines(
            CreateFulfillmentCommand command,
            Map<UUID, OrderAllocationItemView> orderItemsInWarehouse,
            Map<UUID, BigDecimal> remainingAllocatableByItemId
    ) {
        List<PlannedAllocationLine> planned = new ArrayList<>();
        if (command.items() == null || command.items().isEmpty()) {
            for (OrderAllocationItemView item : orderItemsInWarehouse.values()) {
                BigDecimal rem = remainingAllocatableByItemId.getOrDefault(item.orderItemId(), BigDecimal.ZERO);
                if (rem.compareTo(BigDecimal.ZERO) > 0) {
                    planned.add(new PlannedAllocationLine(item, rem, null));
                }
            }
            if (planned.isEmpty()) {
                throw new BusinessRuleException(
                        "NOTHING_REMAINING_TO_FULFILL",
                        "All quantities for this order in warehouse " + command.warehouseId() + " are already fulfilled or allocated"
                );
            }
            return planned;
        }

        Set<UUID> seenOrderItemIds = new LinkedHashSet<>();
        for (FulfillmentAllocationItemCommand req : command.items()) {
            OrderAllocationItemView orderItem = orderItemsInWarehouse.get(req.orderItemId());
            if (orderItem == null) {
                throw new BusinessRuleException(
                        "ORDER_ITEM_WAREHOUSE_MISMATCH",
                        "Order item " + req.orderItemId() + " is not allocated to warehouse " + command.warehouseId()
                );
            }
            if (!seenOrderItemIds.add(req.orderItemId())) {
                throw new BusinessRuleException("DUPLICATE_ORDER_ITEM", "Duplicate orderItemId in fulfillment: " + req.orderItemId());
            }
            BigDecimal qty = MoneyConstants.normalizeStorageAmount(req.quantity());
            if (qty.compareTo(BigDecimal.ZERO) <= 0) {
                throw new BusinessRuleException("INVALID_QUANTITY", "Fulfillment item quantity must be positive");
            }
            BigDecimal rem = remainingAllocatableByItemId.getOrDefault(req.orderItemId(), BigDecimal.ZERO);
            if (qty.compareTo(rem) > 0) {
                throw new BusinessRuleException(
                        "FULFILLMENT_EXCEEDS_ORDER_QUANTITY",
                        "Requested fulfillment quantity (" + qty + ") exceeds remaining unfulfilled quantity (" + rem + ") for SKU " + orderItem.skuSnapshot()
                );
            }
            planned.add(new PlannedAllocationLine(orderItem, qty, helper.trimToNull(req.binLocation())));
        }
        return planned;
    }

    private PickingTaskItemEntity resolvePickingItemTarget(
            CompletePickingItemCommand line,
            Map<UUID, PickingTaskItemEntity> byTaskItemId,
            Map<UUID, PickingTaskItemEntity> byOrderItemId
    ) {
        if (line.pickingTaskItemId() != null) {
            PickingTaskItemEntity match = byTaskItemId.get(line.pickingTaskItemId());
            if (match == null) {
                throw new ResourceNotFoundException("PickingTaskItem", line.pickingTaskItemId());
            }
            return match;
        }
        if (line.orderItemId() != null) {
            PickingTaskItemEntity match = byOrderItemId.get(line.orderItemId());
            if (match == null) {
                throw new ResourceNotFoundException("PickingTaskItemForOrderItem", line.orderItemId());
            }
            return match;
        }
        throw new BusinessRuleException("PICKING_ITEM_IDENTIFIER_REQUIRED", "pickingTaskItemId or orderItemId is required");
    }

    private void validatePickedTracking(
            TrackingConfigurationSummary tracking,
            BigDecimal pickedQty,
            UUID resolvedBatchId,
            List<String> serials
    ) {
        if (pickedQty.compareTo(BigDecimal.ZERO) == 0) {
            return;
        }
        if (tracking.serialTrackingEnabled()) {
            if (pickedQty.stripTrailingZeros().scale() > 0) {
                throw new BusinessRuleException(
                        "INVALID_SERIAL_QUANTITY",
                        "Serial-tracked product picked quantity must be a whole integer"
                );
            }
            if (!serials.isEmpty() && serials.size() != pickedQty.intValueExact()) {
                throw new BusinessRuleException(
                        "SERIAL_COUNT_MISMATCH",
                        "Picked serial count (" + serials.size() + ") must match picked quantity (" + pickedQty + ")"
                );
            }
        }
        if (resolvedBatchId != null && !tracking.batchTrackingEnabled() && !tracking.expiryTrackingEnabled()) {
            throw new BusinessRuleException(
                    "BATCH_NOT_ENABLED_FOR_VARIANT",
                    "Variant does not enable batch or expiry tracking"
            );
        }
    }

    private FulfillmentDetailView loadDetail(UUID companyId, FulfillmentEntity fulfillment) {
        OrderForFulfillmentView order = orderFulfillmentPort.requireOrderForFulfillment(companyId, fulfillment.getSalesOrderId());
        WarehouseSummary warehouse = warehouseLookupPort.findWarehouse(companyId, fulfillment.getWarehouseId()).orElse(null);
        PickingTaskEntity task = pickingTaskRepository.findByCompanyIdAndFulfillmentId(companyId, fulfillment.getId()).orElse(null);
        List<PickingTaskItemEntity> items = pickingTaskItemRepository
                .findAllByCompanyIdAndFulfillmentIdOrderByCreatedAtAsc(companyId, fulfillment.getId());
        List<PackingRecordEntity> packing = packingRecordRepository
                .findAllByCompanyIdAndFulfillmentIdOrderByPackedAtAsc(companyId, fulfillment.getId());
        DispatchRecordEntity dispatch = dispatchRecordRepository
                .findByCompanyIdAndFulfillmentId(companyId, fulfillment.getId())
                .orElse(null);
        List<FulfillmentStatusHistoryEntity> history = historyRepository
                .findAllByCompanyIdAndFulfillmentIdOrderByOccurredAtAsc(companyId, fulfillment.getId());
        return helper.toDetailView(fulfillment, order.orderNumber(), warehouse, task, items, packing, dispatch, history);
    }

    private record PlannedAllocationLine(
            OrderAllocationItemView orderItem,
            BigDecimal quantity,
            String binLocation
    ) {
    }
}
