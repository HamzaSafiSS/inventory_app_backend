package com.company.inventory.inventory.infrastructure;

import com.company.inventory.catalog.application.CatalogLookupPort;
import com.company.inventory.catalog.application.CatalogLookupPort.TrackingConfigurationSummary;
import com.company.inventory.common.api.PagedResponse;
import com.company.inventory.common.application.security.AuthenticatedPrincipal;
import com.company.inventory.common.exception.BadRequestException;
import com.company.inventory.common.exception.ForbiddenException;
import com.company.inventory.common.exception.ResourceNotFoundException;
import com.company.inventory.inventory.application.InventoryOperationsPort;
import com.company.inventory.inventory.application.InventoryService;
import com.company.inventory.inventory.application.MovementFilterCriteria;
import com.company.inventory.inventory.domain.BatchStatus;
import com.company.inventory.inventory.domain.InventoryBalanceEntity;
import com.company.inventory.inventory.domain.InventoryBatchEntity;
import com.company.inventory.inventory.domain.InventoryMovementEntity;
import com.company.inventory.inventory.domain.InventorySerialItemEntity;
import com.company.inventory.inventory.domain.MovementType;
import com.company.inventory.inventory.domain.ReservationStatus;
import com.company.inventory.inventory.domain.SerialItemStatus;
import com.company.inventory.inventory.domain.StockAdjustmentEntity;
import com.company.inventory.inventory.domain.StockCountEntity;
import com.company.inventory.inventory.domain.StockCountItemEntity;
import com.company.inventory.inventory.domain.StockCountStatus;
import com.company.inventory.inventory.domain.StockReservationEntity;
import com.company.inventory.inventory.domain.StockReservationItemEntity;
import com.company.inventory.organization.application.WarehouseLookupPort;
import com.company.inventory.tenant.application.TenantContextPort;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
class JpaInventoryService implements InventoryOperationsPort, InventoryService {

    private final InventoryBalanceRepository balanceRepository;
    private final InventoryBatchRepository batchRepository;
    private final InventorySerialItemRepository serialRepository;
    private final InventoryMovementRepository movementRepository;
    private final StockReservationRepository reservationRepository;
    private final StockReservationItemRepository reservationItemRepository;
    private final StockAdjustmentRepository adjustmentRepository;
    private final StockCountRepository stockCountRepository;
    private final StockCountItemRepository stockCountItemRepository;
    private final JpaInventoryOperationsHandler operationsHandler;
    private final JpaInventoryAdjustmentAndCountHandler adjustmentHandler;
    private final InventorySupportHelper helper;
    private final CatalogLookupPort catalogLookupPort;
    private final WarehouseLookupPort warehouseLookupPort;
    private final TenantContextPort tenantContextPort;

    JpaInventoryService(
            InventoryBalanceRepository balanceRepository,
            InventoryBatchRepository batchRepository,
            InventorySerialItemRepository serialRepository,
            InventoryMovementRepository movementRepository,
            StockReservationRepository reservationRepository,
            StockReservationItemRepository reservationItemRepository,
            StockAdjustmentRepository adjustmentRepository,
            StockCountRepository stockCountRepository,
            StockCountItemRepository stockCountItemRepository,
            JpaInventoryOperationsHandler operationsHandler,
            JpaInventoryAdjustmentAndCountHandler adjustmentHandler,
            InventorySupportHelper helper,
            CatalogLookupPort catalogLookupPort,
            WarehouseLookupPort warehouseLookupPort,
            TenantContextPort tenantContextPort
    ) {
        this.balanceRepository = balanceRepository;
        this.batchRepository = batchRepository;
        this.serialRepository = serialRepository;
        this.movementRepository = movementRepository;
        this.reservationRepository = reservationRepository;
        this.reservationItemRepository = reservationItemRepository;
        this.adjustmentRepository = adjustmentRepository;
        this.stockCountRepository = stockCountRepository;
        this.stockCountItemRepository = stockCountItemRepository;
        this.operationsHandler = operationsHandler;
        this.adjustmentHandler = adjustmentHandler;
        this.helper = helper;
        this.catalogLookupPort = catalogLookupPort;
        this.warehouseLookupPort = warehouseLookupPort;
        this.tenantContextPort = tenantContextPort;
    }

    // InventoryOperationsPort
    @Override
    @Transactional
    public MovementView receiveStock(ReceiveStockCommand command) {
        return operationsHandler.receiveStock(command);
    }

    @Override
    @Transactional
    public MovementView dispatchStock(DispatchStockCommand command) {
        return operationsHandler.dispatchStock(command);
    }

    @Override
    @Transactional
    public ReservationView reserveStock(ReserveStockCommand command) {
        return operationsHandler.reserveStock(command);
    }

    @Override
    @Transactional
    public ReservationView releaseReservation(
            UUID companyId,
            UUID reservationId,
            String reason,
            UUID actorUserId,
            String actorType,
            String ipAddress
    ) {
        return operationsHandler.releaseReservation(companyId, reservationId, reason, actorUserId, actorType, ipAddress);
    }

    @Override
    @Transactional
    public int expireStaleReservations(UUID companyId, UUID actorUserId, String actorType) {
        return operationsHandler.expireStaleReservations(companyId, actorUserId, actorType);
    }

    @Override
    @Transactional
    public List<UUID> expireStaleOrderReservations(UUID companyId, UUID actorUserId, String actorType) {
        return operationsHandler.expireStaleOrderReservations(companyId, actorUserId, actorType);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<ReservationView> findReservation(UUID companyId, UUID reservationId) {
        return operationsHandler.findReservation(companyId, reservationId);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<UUID> findBatchIdByNumber(
            UUID companyId,
            UUID warehouseId,
            UUID productVariantId,
            String batchNumber
    ) {
        return operationsHandler.findBatchIdByNumber(companyId, warehouseId, productVariantId, batchNumber);
    }

    @Override
    @Transactional(readOnly = true)
    public AvailabilityView checkAvailability(UUID companyId, UUID warehouseId, UUID productVariantId) {
        return operationsHandler.checkAvailability(companyId, warehouseId, productVariantId);
    }

    @Override
    @Transactional
    public MovementView receiveReturnedGoods(ReceiveReturnedGoodsCommand command) {
        return operationsHandler.receiveReturnedGoods(command);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<OriginalDispatchCostView> findOriginalDispatchCost(
            UUID companyId,
            UUID salesOrderId,
            UUID warehouseId,
            UUID productVariantId
    ) {
        return operationsHandler.findOriginalDispatchCost(companyId, salesOrderId, warehouseId, productVariantId);
    }

    // InventoryService
    @Override
    @Transactional(readOnly = true)
    public PagedResponse<InventoryBalanceView> listBalances(
            AuthenticatedPrincipal principal,
            UUID warehouseId,
            UUID productVariantId,
            Pageable pageable
    ) {
        UUID companyId = prepareTenant(principal, warehouseId);
        if (!principal.companyWideLocationAccess() && principal.allowedWarehouseIds().isEmpty()) {
            return PagedResponse.from(Page.empty(pageable));
        }

        Specification<InventoryBalanceEntity> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("companyId"), companyId));
            if (warehouseId != null) {
                predicates.add(cb.equal(root.get("warehouseId"), warehouseId));
            } else if (!principal.companyWideLocationAccess()) {
                predicates.add(root.get("warehouseId").in(principal.allowedWarehouseIds()));
            }
            if (productVariantId != null) {
                predicates.add(cb.equal(root.get("productVariantId"), productVariantId));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };

        Page<InventoryBalanceEntity> page = balanceRepository.findAll(spec, pageable);
        LocalDate today = helper.todayUtc();
        Map<UUID, TrackingConfigurationSummary> trackingCache = new LinkedHashMap<>();
        Page<InventoryBalanceView> mapped = page.map(b -> {
            TrackingConfigurationSummary cfg = trackingCache.computeIfAbsent(
                    b.getProductVariantId(),
                    vid -> catalogLookupPort.findTrackingConfiguration(companyId, vid)
                            .orElse(new TrackingConfigurationSummary(vid, true, false, false, false))
            );
            return helper.toBalanceView(
                    b,
                    cfg.batchTrackingEnabled() || cfg.expiryTrackingEnabled(),
                    cfg.expiryTrackingEnabled(),
                    today
            );
        });
        return PagedResponse.from(mapped);
    }

    @Override
    @Transactional(readOnly = true)
    public InventoryBalanceView getBalance(
            AuthenticatedPrincipal principal,
            UUID warehouseId,
            UUID productVariantId
    ) {
        UUID companyId = prepareTenant(principal, warehouseId);
        warehouseLookupPort.requireWarehouse(companyId, warehouseId);
        catalogLookupPort.requireVariant(companyId, productVariantId);
        TrackingConfigurationSummary tracking = catalogLookupPort.requireTrackingConfiguration(
                companyId, productVariantId);
        InventoryBalanceEntity entity = balanceRepository
                .findByCompanyIdAndWarehouseIdAndProductVariantId(companyId, warehouseId, productVariantId)
                .orElseGet(() -> new InventoryBalanceEntity(companyId, warehouseId, productVariantId));
        return helper.toBalanceView(
                entity,
                tracking.batchTrackingEnabled() || tracking.expiryTrackingEnabled(),
                tracking.expiryTrackingEnabled(),
                helper.todayUtc()
        );
    }

    @Override
    @Transactional(readOnly = true)
    public AvailabilityView getAvailability(
            AuthenticatedPrincipal principal,
            UUID warehouseId,
            UUID productVariantId
    ) {
        UUID companyId = prepareTenant(principal, warehouseId);
        return operationsHandler.checkAvailability(companyId, warehouseId, productVariantId);
    }

    @Override
    @Transactional(readOnly = true)
    public PagedResponse<InventoryBatchView> listBatches(
            AuthenticatedPrincipal principal,
            UUID warehouseId,
            UUID productVariantId,
            String status,
            Pageable pageable
    ) {
        UUID companyId = prepareTenant(principal, warehouseId);
        if (!principal.companyWideLocationAccess() && principal.allowedWarehouseIds().isEmpty()) {
            return PagedResponse.from(Page.empty(pageable));
        }
        BatchStatus parsedStatus = parseBatchStatus(status);
        Specification<InventoryBatchEntity> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("companyId"), companyId));
            if (warehouseId != null) {
                predicates.add(cb.equal(root.get("warehouseId"), warehouseId));
            } else if (!principal.companyWideLocationAccess()) {
                predicates.add(root.get("warehouseId").in(principal.allowedWarehouseIds()));
            }
            if (productVariantId != null) {
                predicates.add(cb.equal(root.get("productVariantId"), productVariantId));
            }
            if (parsedStatus != null) {
                predicates.add(cb.equal(root.get("status"), parsedStatus));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };
        LocalDate today = helper.todayUtc();
        return PagedResponse.from(batchRepository.findAll(spec, pageable).map(b -> helper.toBatchView(b, today)));
    }

    @Override
    @Transactional(readOnly = true)
    public PagedResponse<InventorySerialItemView> listSerialItems(
            AuthenticatedPrincipal principal,
            UUID warehouseId,
            UUID productVariantId,
            String status,
            Pageable pageable
    ) {
        UUID companyId = prepareTenant(principal, warehouseId);
        if (!principal.companyWideLocationAccess() && principal.allowedWarehouseIds().isEmpty()) {
            return PagedResponse.from(Page.empty(pageable));
        }
        SerialItemStatus parsedStatus = parseSerialStatus(status);
        Specification<InventorySerialItemEntity> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("companyId"), companyId));
            if (warehouseId != null) {
                predicates.add(cb.equal(root.get("warehouseId"), warehouseId));
            } else if (!principal.companyWideLocationAccess()) {
                predicates.add(root.get("warehouseId").in(principal.allowedWarehouseIds()));
            }
            if (productVariantId != null) {
                predicates.add(cb.equal(root.get("productVariantId"), productVariantId));
            }
            if (parsedStatus != null) {
                predicates.add(cb.equal(root.get("status"), parsedStatus));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };
        return PagedResponse.from(serialRepository.findAll(spec, pageable).map(helper::toSerialView));
    }

    @Override
    @Transactional(readOnly = true)
    public PagedResponse<MovementView> listMovements(
            AuthenticatedPrincipal principal,
            MovementFilterCriteria criteria,
            Pageable pageable
    ) {
        MovementFilterCriteria resolved = criteria != null ? criteria : new MovementFilterCriteria();
        resolved.validateDateRange();
        UUID companyId = prepareTenant(principal, resolved.getWarehouseId());
        if (!principal.companyWideLocationAccess() && principal.allowedWarehouseIds().isEmpty()) {
            return PagedResponse.from(Page.empty(pageable));
        }
        MovementType movementType = parseMovementType(resolved.getMovementType());

        Specification<InventoryMovementEntity> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("companyId"), companyId));
            if (resolved.getWarehouseId() != null) {
                predicates.add(cb.equal(root.get("warehouseId"), resolved.getWarehouseId()));
            } else if (!principal.companyWideLocationAccess()) {
                predicates.add(root.get("warehouseId").in(principal.allowedWarehouseIds()));
            }
            if (resolved.getProductVariantId() != null) {
                predicates.add(cb.equal(root.get("productVariantId"), resolved.getProductVariantId()));
            }
            if (movementType != null) {
                predicates.add(cb.equal(root.get("movementType"), movementType));
            }
            String refType = helper.trimToNull(resolved.getReferenceType());
            if (refType != null) {
                predicates.add(cb.equal(cb.upper(root.get("referenceType")), refType.toUpperCase(Locale.ROOT)));
            }
            String search = resolved.normalizedSearch();
            if (search != null) {
                String pattern = "%" + search.toLowerCase(Locale.ROOT) + "%";
                predicates.add(cb.or(
                        cb.like(cb.lower(cb.coalesce(root.get("referenceCode"), "")), pattern),
                        cb.like(cb.lower(cb.coalesce(root.get("batchNumber"), "")), pattern),
                        cb.like(cb.lower(cb.coalesce(root.get("reason"), "")), pattern)
                ));
            }
            if (resolved.getFromDate() != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("occurredAt"), resolved.getFromDate()));
            }
            if (resolved.getToDate() != null) {
                predicates.add(cb.lessThanOrEqualTo(root.get("occurredAt"), resolved.getToDate()));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };

        boolean includeCost = principal.hasPermission("INVENTORY_COST_VIEW");
        return PagedResponse.from(movementRepository.findAll(spec, pageable).map(m -> helper.toMovementView(m, includeCost)));
    }

    @Override
    @Transactional
    public MovementView stockIn(
            AuthenticatedPrincipal principal,
            StockInApiCommand command,
            String ipAddress
    ) {
        UUID companyId = prepareTenant(principal, command.warehouseId());
        boolean includeCost = principal.hasPermission("INVENTORY_COST_VIEW");
        if (command.unitCost() != null && !includeCost) {
            throw new ForbiddenException(
                    "COST_VISIBILITY_REQUIRED",
                    "You do not have permission to view or submit unit acquisition cost"
            );
        }
        return operationsHandler.receiveStock(new ReceiveStockCommand(
                companyId,
                command.warehouseId(),
                command.productVariantId(),
                command.quantity(),
                command.unitCost(),
                command.currency(),
                "STOCK_IN",
                command.batchNumber(),
                command.manufactureDate(),
                command.expiryDate(),
                command.serialNumbers(),
                "STOCK_IN",
                null,
                command.referenceCode(),
                command.reason(),
                principal.principalId(),
                principal.actorType(),
                ipAddress
        ), includeCost);
    }

    @Override
    @Transactional(readOnly = true)
    public PagedResponse<ReservationView> listReservations(
            AuthenticatedPrincipal principal,
            UUID warehouseId,
            String status,
            Pageable pageable
    ) {
        UUID companyId = prepareTenant(principal, warehouseId);
        if (!principal.companyWideLocationAccess() && principal.allowedWarehouseIds().isEmpty()) {
            return PagedResponse.from(Page.empty(pageable));
        }
        ReservationStatus parsedStatus = parseReservationStatus(status);

        Specification<StockReservationEntity> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("companyId"), companyId));
            if (parsedStatus != null) {
                predicates.add(cb.equal(root.get("status"), parsedStatus));
            }
            if (warehouseId != null || !principal.companyWideLocationAccess()) {
                Subquery<UUID> itemSubquery = query.subquery(UUID.class);
                Root<StockReservationItemEntity> itemRoot = itemSubquery.from(StockReservationItemEntity.class);
                List<Predicate> subPreds = new ArrayList<>();
                subPreds.add(cb.equal(itemRoot.get("companyId"), companyId));
                subPreds.add(cb.equal(itemRoot.get("reservationId"), root.get("id")));
                if (warehouseId != null) {
                    subPreds.add(cb.equal(itemRoot.get("warehouseId"), warehouseId));
                } else {
                    subPreds.add(itemRoot.get("warehouseId").in(principal.allowedWarehouseIds()));
                }
                itemSubquery.select(itemRoot.get("reservationId")).where(subPreds.toArray(Predicate[]::new));
                predicates.add(root.get("id").in(itemSubquery));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };

        Page<StockReservationEntity> page = reservationRepository.findAll(spec, pageable);
        Page<ReservationView> mapped = page.map(r -> helper.toReservationView(
                r,
                reservationItemRepository.findAllByCompanyIdAndReservationIdOrderByCreatedAtAsc(companyId, r.getId())
        ));
        return PagedResponse.from(mapped);
    }

    @Override
    @Transactional(readOnly = true)
    public ReservationView getReservation(AuthenticatedPrincipal principal, UUID reservationId) {
        UUID companyId = prepareTenant(principal, null);
        StockReservationEntity reservation = reservationRepository.findByIdAndCompanyId(reservationId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("StockReservation", reservationId));
        List<StockReservationItemEntity> items = reservationItemRepository
                .findAllByCompanyIdAndReservationIdOrderByCreatedAtAsc(companyId, reservationId);
        if (!principal.companyWideLocationAccess()) {
            boolean hasAccess = items.stream()
                    .anyMatch(i -> principal.allowedWarehouseIds().contains(i.getWarehouseId()));
            if (!hasAccess) {
                throw new ForbiddenException("LOCATION_ACCESS_DENIED", "You do not have access to this reservation");
            }
        }
        return helper.toReservationView(reservation, items);
    }

    @Override
    @Transactional
    public ReservationView createReservation(
            AuthenticatedPrincipal principal,
            CreateReservationApiCommand command,
            String ipAddress
    ) {
        UUID companyId = prepareTenant(principal, null);
        for (ReservationLineRequest line : command.lines()) {
            helper.enforceWarehouseAccess(principal, line.warehouseId());
        }
        List<ReservationLineInput> lines = command.lines().stream()
                .map(l -> new ReservationLineInput(
                        l.warehouseId(),
                        l.productVariantId(),
                        l.batchId(),
                        l.quantity(),
                        l.serialNumbers()
                ))
                .toList();
        return operationsHandler.reserveStock(new ReserveStockCommand(
                companyId,
                command.reservationReference(),
                command.referenceType(),
                command.referenceId(),
                command.reservationPolicy(),
                command.expiresAt(),
                lines,
                principal.principalId(),
                principal.actorType(),
                ipAddress
        ));
    }

    @Override
    @Transactional
    public ReservationView releaseReservation(
            AuthenticatedPrincipal principal,
            UUID reservationId,
            String reason,
            String ipAddress
    ) {
        UUID companyId = prepareTenant(principal, null);
        List<StockReservationItemEntity> items = reservationItemRepository
                .findAllByCompanyIdAndReservationIdOrderByCreatedAtAsc(companyId, reservationId);
        for (StockReservationItemEntity item : items) {
            helper.enforceWarehouseAccess(principal, item.getWarehouseId());
        }
        return operationsHandler.releaseReservation(
                companyId,
                reservationId,
                reason,
                principal.principalId(),
                principal.actorType(),
                ipAddress
        );
    }

    @Override
    @Transactional
    public int expireStaleReservations(AuthenticatedPrincipal principal, String ipAddress) {
        UUID companyId = prepareTenant(principal, null);
        return operationsHandler.expireStaleReservations(companyId, principal.principalId(), principal.actorType());
    }

    @Override
    @Transactional(readOnly = true)
    public PagedResponse<StockAdjustmentView> listAdjustments(
            AuthenticatedPrincipal principal,
            UUID warehouseId,
            UUID productVariantId,
            Pageable pageable
    ) {
        UUID companyId = prepareTenant(principal, warehouseId);
        if (!principal.companyWideLocationAccess() && principal.allowedWarehouseIds().isEmpty()) {
            return PagedResponse.from(Page.empty(pageable));
        }
        Specification<StockAdjustmentEntity> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("companyId"), companyId));
            if (warehouseId != null) {
                predicates.add(cb.equal(root.get("warehouseId"), warehouseId));
            } else if (!principal.companyWideLocationAccess()) {
                predicates.add(root.get("warehouseId").in(principal.allowedWarehouseIds()));
            }
            if (productVariantId != null) {
                predicates.add(cb.equal(root.get("productVariantId"), productVariantId));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };
        boolean includeCost = principal.hasPermission("INVENTORY_COST_VIEW");
        return PagedResponse.from(adjustmentRepository.findAll(spec, pageable).map(a -> helper.toAdjustmentView(a, includeCost)));
    }

    @Override
    @Transactional
    public StockAdjustmentView createAdjustment(
            AuthenticatedPrincipal principal,
            CreateAdjustmentCommand command,
            String ipAddress
    ) {
        return adjustmentHandler.createAdjustment(principal, command, ipAddress);
    }

    @Override
    @Transactional(readOnly = true)
    public PagedResponse<StockCountView> listStockCounts(
            AuthenticatedPrincipal principal,
            UUID warehouseId,
            String status,
            Pageable pageable
    ) {
        UUID companyId = prepareTenant(principal, warehouseId);
        if (!principal.companyWideLocationAccess() && principal.allowedWarehouseIds().isEmpty()) {
            return PagedResponse.from(Page.empty(pageable));
        }
        StockCountStatus parsedStatus = parseCountStatus(status);
        Specification<StockCountEntity> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("companyId"), companyId));
            if (warehouseId != null) {
                predicates.add(cb.equal(root.get("warehouseId"), warehouseId));
            } else if (!principal.companyWideLocationAccess()) {
                predicates.add(root.get("warehouseId").in(principal.allowedWarehouseIds()));
            }
            if (parsedStatus != null) {
                predicates.add(cb.equal(root.get("status"), parsedStatus));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };
        return PagedResponse.from(stockCountRepository.findAll(spec, pageable).map(c -> helper.toStockCountView(
                c,
                stockCountItemRepository.findAllByCompanyIdAndStockCountIdOrderByCreatedAtAsc(companyId, c.getId())
        )));
    }

    @Override
    @Transactional
    public StockCountView createStockCount(
            AuthenticatedPrincipal principal,
            CreateStockCountCommand command,
            String ipAddress
    ) {
        return adjustmentHandler.createStockCount(principal, command, ipAddress);
    }

    @Override
    @Transactional(readOnly = true)
    public StockCountView getStockCount(AuthenticatedPrincipal principal, UUID stockCountId) {
        UUID companyId = prepareTenant(principal, null);
        StockCountEntity count = stockCountRepository.findByIdAndCompanyId(stockCountId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("StockCount", stockCountId));
        helper.enforceWarehouseAccess(principal, count.getWarehouseId());
        List<StockCountItemEntity> items = stockCountItemRepository
                .findAllByCompanyIdAndStockCountIdOrderByCreatedAtAsc(companyId, stockCountId);
        return helper.toStockCountView(count, items);
    }

    @Override
    @Transactional
    public StockCountView completeStockCount(
            AuthenticatedPrincipal principal,
            UUID stockCountId,
            CompleteStockCountCommand command,
            String ipAddress
    ) {
        return adjustmentHandler.completeStockCount(principal, stockCountId, command, ipAddress);
    }

    private UUID prepareTenant(AuthenticatedPrincipal principal, UUID warehouseId) {
        UUID companyId = helper.requireCompanyId(principal);
        tenantContextPort.applyTransactionTenantContext(companyId);
        helper.enforceWarehouseAccess(principal, warehouseId);
        return companyId;
    }

    private BatchStatus parseBatchStatus(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return BatchStatus.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException("INVALID_BATCH_STATUS", "Invalid batch status: " + raw);
        }
    }

    private SerialItemStatus parseSerialStatus(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return SerialItemStatus.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException("INVALID_SERIAL_STATUS", "Invalid serial status: " + raw);
        }
    }

    private MovementType parseMovementType(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return MovementType.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException("INVALID_MOVEMENT_TYPE", "Invalid movement type: " + raw);
        }
    }

    private ReservationStatus parseReservationStatus(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return ReservationStatus.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException("INVALID_RESERVATION_STATUS", "Invalid reservation status: " + raw);
        }
    }

    private StockCountStatus parseCountStatus(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return StockCountStatus.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException("INVALID_COUNT_STATUS", "Invalid stock count status: " + raw);
        }
    }
}

