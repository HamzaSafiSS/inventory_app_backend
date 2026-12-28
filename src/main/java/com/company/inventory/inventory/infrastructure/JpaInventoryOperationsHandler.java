package com.company.inventory.inventory.infrastructure;

import com.company.inventory.audit.application.AuditEventPublisher;
import com.company.inventory.audit.application.AuditEventRequest;
import com.company.inventory.background.application.OutboxEventPublisher;
import com.company.inventory.background.application.OutboxEventRequest;
import com.company.inventory.catalog.application.CatalogLookupPort;
import com.company.inventory.catalog.application.CatalogLookupPort.ProductVariantSummary;
import com.company.inventory.catalog.application.CatalogLookupPort.TrackingConfigurationSummary;
import com.company.inventory.common.domain.MoneyConstants;
import com.company.inventory.common.exception.BadRequestException;
import com.company.inventory.common.exception.BusinessRuleException;
import com.company.inventory.common.exception.ConflictException;
import com.company.inventory.common.exception.ResourceNotFoundException;
import com.company.inventory.costing.application.CostingPort;
import com.company.inventory.costing.application.CostingPort.ConsumeFifoCommand;
import com.company.inventory.costing.application.CostingPort.CostLayerView;
import com.company.inventory.costing.application.CostingPort.CreateCostLayerCommand;
import com.company.inventory.costing.application.CostingPort.FifoConsumptionResult;
import com.company.inventory.inventory.application.InventoryOperationsPort.AvailabilityView;
import com.company.inventory.inventory.application.InventoryOperationsPort.DispatchStockCommand;
import com.company.inventory.inventory.application.InventoryOperationsPort.MovementView;
import com.company.inventory.inventory.application.InventoryOperationsPort.OriginalDispatchCostView;
import com.company.inventory.inventory.application.InventoryOperationsPort.ReceiveReturnedGoodsCommand;
import com.company.inventory.inventory.application.InventoryOperationsPort.ReceiveStockCommand;
import com.company.inventory.inventory.application.InventoryOperationsPort.ReservationLineInput;
import com.company.inventory.inventory.application.InventoryOperationsPort.ReservationView;
import com.company.inventory.inventory.application.InventoryOperationsPort.ReserveStockCommand;
import com.company.inventory.inventory.domain.BatchStatus;
import com.company.inventory.inventory.domain.InventoryBalanceEntity;
import com.company.inventory.inventory.domain.InventoryBatchEntity;
import com.company.inventory.inventory.domain.InventoryMovementEntity;
import com.company.inventory.inventory.domain.InventorySerialItemEntity;
import com.company.inventory.inventory.domain.MovementType;
import com.company.inventory.inventory.domain.ReservationReferenceType;
import com.company.inventory.inventory.domain.ReservationStatus;
import com.company.inventory.inventory.domain.SerialItemStatus;
import com.company.inventory.inventory.domain.StockReservationEntity;
import com.company.inventory.inventory.domain.StockReservationItemEntity;
import com.company.inventory.inventory.infrastructure.InventorySupportHelper.WarehouseVariantKey;
import com.company.inventory.organization.application.WarehouseLookupPort;
import com.company.inventory.tenant.application.CompanyManagementPort;
import com.company.inventory.tenant.application.CompanyManagementPort.InventoryPolicySnapshot;
import com.company.inventory.tenant.application.CompanyView;
import com.company.inventory.tenant.application.TenantContextPort;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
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

@Component
class JpaInventoryOperationsHandler {

    private final InventoryBalanceRepository balanceRepository;
    private final InventoryBatchRepository batchRepository;
    private final InventorySerialItemRepository serialRepository;
    private final StockReservationRepository reservationRepository;
    private final StockReservationItemRepository reservationItemRepository;
    private final InventoryMovementRepository movementRepository;
    private final InventorySupportHelper helper;
    private final CostingPort costingPort;
    private final CatalogLookupPort catalogLookupPort;
    private final WarehouseLookupPort warehouseLookupPort;
    private final CompanyManagementPort companyManagementPort;
    private final TenantContextPort tenantContextPort;
    private final OutboxEventPublisher outboxEventPublisher;
    private final AuditEventPublisher auditEventPublisher;

    JpaInventoryOperationsHandler(
            InventoryBalanceRepository balanceRepository,
            InventoryBatchRepository batchRepository,
            InventorySerialItemRepository serialRepository,
            StockReservationRepository reservationRepository,
            StockReservationItemRepository reservationItemRepository,
            InventoryMovementRepository movementRepository,
            InventorySupportHelper helper,
            CostingPort costingPort,
            CatalogLookupPort catalogLookupPort,
            WarehouseLookupPort warehouseLookupPort,
            CompanyManagementPort companyManagementPort,
            TenantContextPort tenantContextPort,
            OutboxEventPublisher outboxEventPublisher,
            AuditEventPublisher auditEventPublisher
    ) {
        this.balanceRepository = balanceRepository;
        this.batchRepository = batchRepository;
        this.serialRepository = serialRepository;
        this.reservationRepository = reservationRepository;
        this.reservationItemRepository = reservationItemRepository;
        this.movementRepository = movementRepository;
        this.helper = helper;
        this.costingPort = costingPort;
        this.catalogLookupPort = catalogLookupPort;
        this.warehouseLookupPort = warehouseLookupPort;
        this.companyManagementPort = companyManagementPort;
        this.tenantContextPort = tenantContextPort;
        this.outboxEventPublisher = outboxEventPublisher;
        this.auditEventPublisher = auditEventPublisher;
    }

    @Transactional
    MovementView receiveStock(ReceiveStockCommand command) {
        return receiveStock(command, true);
    }

    @Transactional
    MovementView receiveStock(ReceiveStockCommand command, boolean includeCost) {
        BigDecimal qty = MoneyConstants.normalizeStorageAmount(command.quantity());
        if (qty == null || qty.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessRuleException("INVALID_QUANTITY", "Stock-in quantity must be greater than zero");
        }
        tenantContextPort.applyTransactionTenantContext(command.companyId());
        BigDecimal resolvedUnitCost = command.unitCost() != null
                ? MoneyConstants.normalizeStorageAmount(command.unitCost())
                : costingPort.findLatestUnitCost(command.companyId(), command.warehouseId(), command.productVariantId())
                        .orElseThrow(() -> new BusinessRuleException(
                                "UNIT_COST_REQUIRED",
                                "unitCost is required when adding initial stock with no prior FIFO cost layer"
                        ));
        String costSourceType = helper.trimToNull(command.costSourceType()) != null
                ? command.costSourceType()
                : "STOCK_IN";
        String referenceType = helper.trimToNull(command.referenceType()) != null
                ? command.referenceType()
                : "STOCK_IN";
        return performInspectedReceipt(
                new InspectedReceiptInput(
                        command.companyId(),
                        command.warehouseId(),
                        command.productVariantId(),
                        qty,
                        BigDecimal.ZERO,
                        BigDecimal.ZERO,
                        resolvedUnitCost,
                        command.currency(),
                        costSourceType,
                        command.batchNumber(),
                        command.manufactureDate(),
                        command.expiryDate(),
                        command.serialNumbers(),
                        List.of(),
                        List.of(),
                        referenceType,
                        command.referenceId(),
                        command.referenceCode(),
                        command.reason(),
                        command.actorUserId(),
                        command.actorType(),
                        command.ipAddress()
                ),
                "STOCK_IN",
                null,
                null,
                MovementType.RECEIPT,
                "INVENTORY_STOCK_IN",
                false,
                includeCost
        );
    }

    @Transactional
    MovementView receiveReturnedGoods(ReceiveReturnedGoodsCommand command) {
        InspectedReceiptInput inspected = new InspectedReceiptInput(
                command.companyId(),
                command.warehouseId(),
                command.productVariantId(),
                command.acceptedQuantity(),
                command.damagedQuantity(),
                command.quarantinedQuantity(),
                command.unitCost(),
                command.currency(),
                "RETURN_RESTOCK",
                command.batchNumber(),
                command.manufactureDate(),
                command.expiryDate(),
                command.acceptedSerialNumbers(),
                command.damagedSerialNumbers(),
                command.quarantinedSerialNumbers(),
                "RETURN_REQUEST",
                command.referenceId(),
                command.referenceCode(),
                command.reason(),
                command.actorUserId(),
                command.actorType(),
                command.ipAddress()
        );
        return performInspectedReceipt(
                inspected,
                "RETURN_RESTOCK",
                command.originCostLayerId(),
                command.costSourceReferenceId(),
                MovementType.RETURN_RECEIPT,
                "INVENTORY_RETURN_RESTOCKED",
                true,
                true
        );
    }

    private MovementView performInspectedReceipt(
            InspectedReceiptInput command,
            String defaultCostSourceType,
            UUID originCostLayerId,
            UUID costSourceReferenceId,
            MovementType primaryMovementType,
            String auditAction,
            boolean allowDispatchedSerialReentry,
            boolean includeCost
    ) {
        UUID companyId = command.companyId();
        CompanyView company = companyManagementPort.requireActiveCompany(companyId);
        tenantContextPort.applyTransactionTenantContext(companyId);
        warehouseLookupPort.requireActiveWarehouse(companyId, command.warehouseId());
        catalogLookupPort.requireActiveVariant(companyId, command.productVariantId());
        TrackingConfigurationSummary tracking = catalogLookupPort.requireTrackingConfiguration(
                companyId, command.productVariantId());

        BigDecimal acceptedQty = nonNegativeOrZero(command.acceptedQuantity(), "acceptedQuantity");
        BigDecimal damagedQty = nonNegativeOrZero(command.damagedQuantity(), "damagedQuantity");
        BigDecimal quarantinedQty = nonNegativeOrZero(command.quarantinedQuantity(), "quarantinedQuantity");
        BigDecimal totalQty = MoneyConstants.normalizeStorageAmount(acceptedQty.add(damagedQty).add(quarantinedQty));
        if (totalQty.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessRuleException("INVALID_QUANTITY", "Total received stock quantity must be greater than zero");
        }
        if (command.unitCost() == null || command.unitCost().compareTo(BigDecimal.ZERO) < 0) {
            throw new BusinessRuleException("INVALID_UNIT_COST", "Unit cost must be zero or greater");
        }
        String currency = resolveCurrency(command.currency(), company.defaultCurrency());
        helper.validateBatchAndExpiryInputs(tracking, command.batchNumber(), command.expiryDate(), true);
        if (command.manufactureDate() != null
                && command.expiryDate() != null
                && command.expiryDate().isBefore(command.manufactureDate())) {
            throw new BusinessRuleException(
                    "INVALID_BATCH_DATES",
                    "Expiry date cannot be earlier than manufacture date"
            );
        }

        List<String> acceptedSerials = acceptedQty.compareTo(BigDecimal.ZERO) > 0
                ? helper.normalizeAndValidateSerials(tracking, acceptedQty, command.acceptedSerialNumbers(), true)
                : validateNoUnexpectedSerials(tracking, command.acceptedSerialNumbers());
        List<String> damagedSerials = damagedQty.compareTo(BigDecimal.ZERO) > 0
                ? helper.normalizeAndValidateSerials(tracking, damagedQty, command.damagedSerialNumbers(), true)
                : validateNoUnexpectedSerials(tracking, command.damagedSerialNumbers());
        List<String> quarantinedSerials = quarantinedQty.compareTo(BigDecimal.ZERO) > 0
                ? helper.normalizeAndValidateSerials(tracking, quarantinedQty, command.quarantinedSerialNumbers(), true)
                : validateNoUnexpectedSerials(tracking, command.quarantinedSerialNumbers());

        List<String> allSerials = new ArrayList<>(acceptedSerials.size() + damagedSerials.size() + quarantinedSerials.size());
        allSerials.addAll(acceptedSerials);
        allSerials.addAll(damagedSerials);
        allSerials.addAll(quarantinedSerials);
        if (new LinkedHashSet<>(allSerials).size() != allSerials.size()) {
            throw new BusinessRuleException(
                    "DUPLICATE_SERIAL_NUMBER",
                    "Duplicate serial numbers across inspection buckets are not allowed"
            );
        }

        LocalDate today = helper.todayUtc();
        if (tracking.expiryTrackingEnabled() && command.expiryDate() != null && command.expiryDate().isBefore(today)) {
            throw new BusinessRuleException("EXPIRED_STOCK_RECEIPT", "Cannot receive already expired stock into active inventory");
        }

        InventoryBalanceEntity balance = helper.lockAndGetOrCreateBalance(
                companyId, command.warehouseId(), command.productVariantId());
        BigDecimal beforeOnHand = balance.getOnHandQuantity();
        BigDecimal beforeReserved = balance.getReservedQuantity();

        InventoryBatchEntity batch = null;
        if (tracking.batchTrackingEnabled()) {
            batch = resolveOrCreateBatchForReceipt(
                    companyId,
                    command.warehouseId(),
                    command.productVariantId(),
                    command.batchNumber(),
                    command.manufactureDate(),
                    command.expiryDate(),
                    acceptedQty,
                    damagedQty,
                    quarantinedQty,
                    today
            );
        }

        balance.receiveInspected(acceptedQty, damagedQty, quarantinedQty);
        balanceRepository.save(balance);

        Instant now = Instant.now();
        String costSourceType = command.costSourceType() != null && !command.costSourceType().isBlank()
                ? command.costSourceType()
                : defaultCostSourceType;
        BigDecimal totalCost = MoneyConstants.normalizeStorageAmount(totalQty.multiply(command.unitCost()));

        InventoryMovementEntity movement = helper.recordMovement(
                companyId,
                command.warehouseId(),
                command.productVariantId(),
                primaryMovementType,
                totalQty,
                beforeOnHand,
                balance.getOnHandQuantity(),
                beforeReserved,
                balance.getReservedQuantity(),
                command.unitCost(),
                totalCost,
                currency,
                batch != null ? batch.getId() : null,
                batch != null ? batch.getBatchNumber() : helper.trimToNull(command.batchNumber()),
                batch != null ? batch.getExpiryDate() : command.expiryDate(),
                allSerials,
                command.referenceType() != null ? command.referenceType() : costSourceType,
                command.referenceId(),
                helper.trimToNull(command.referenceCode()),
                helper.trimToNull(command.reason()),
                command.actorUserId(),
                command.actorType(),
                now
        );

        if (damagedQty.compareTo(BigDecimal.ZERO) > 0) {
            helper.recordMovement(
                    companyId,
                    command.warehouseId(),
                    command.productVariantId(),
                    MovementType.MARK_DAMAGED,
                    damagedQty,
                    balance.getOnHandQuantity(),
                    balance.getOnHandQuantity(),
                    balance.getReservedQuantity(),
                    balance.getReservedQuantity(),
                    command.unitCost(),
                    MoneyConstants.normalizeStorageAmount(damagedQty.multiply(command.unitCost())),
                    currency,
                    batch != null ? batch.getId() : null,
                    batch != null ? batch.getBatchNumber() : helper.trimToNull(command.batchNumber()),
                    batch != null ? batch.getExpiryDate() : command.expiryDate(),
                    damagedSerials,
                    command.referenceType() != null ? command.referenceType() : costSourceType,
                    command.referenceId(),
                    helper.trimToNull(command.referenceCode()),
                    "Damaged quantity recorded during goods inspection",
                    command.actorUserId(),
                    command.actorType(),
                    now
            );
        }

        if (quarantinedQty.compareTo(BigDecimal.ZERO) > 0) {
            helper.recordMovement(
                    companyId,
                    command.warehouseId(),
                    command.productVariantId(),
                    MovementType.MARK_QUARANTINED,
                    quarantinedQty,
                    balance.getOnHandQuantity(),
                    balance.getOnHandQuantity(),
                    balance.getReservedQuantity(),
                    balance.getReservedQuantity(),
                    command.unitCost(),
                    MoneyConstants.normalizeStorageAmount(quarantinedQty.multiply(command.unitCost())),
                    currency,
                    batch != null ? batch.getId() : null,
                    batch != null ? batch.getBatchNumber() : helper.trimToNull(command.batchNumber()),
                    batch != null ? batch.getExpiryDate() : command.expiryDate(),
                    quarantinedSerials,
                    command.referenceType() != null ? command.referenceType() : costSourceType,
                    command.referenceId(),
                    helper.trimToNull(command.referenceCode()),
                    "Quarantined quantity recorded during goods inspection",
                    command.actorUserId(),
                    command.actorType(),
                    now
            );
        }

        CostLayerView layer = costingPort.createLayer(new CreateCostLayerCommand(
                companyId,
                command.warehouseId(),
                command.productVariantId(),
                batch != null ? batch.getId() : null,
                costSourceType,
                costSourceReferenceId != null ? costSourceReferenceId : command.referenceId(),
                helper.trimToNull(command.referenceCode()),
                originCostLayerId,
                null,
                movement.getId(),
                command.unitCost(),
                currency,
                totalQty,
                now,
                now
        ));

        if (tracking.serialTrackingEnabled() && !allSerials.isEmpty()) {
            applyReceiptSerialItems(
                    companyId,
                    command.warehouseId(),
                    command.productVariantId(),
                    batch != null ? batch.getId() : null,
                    layer.id(),
                    allSerials,
                    acceptedSerials,
                    damagedSerials,
                    quarantinedSerials,
                    allowDispatchedSerialReentry
            );
        }

        outboxEventPublisher.publish(new OutboxEventRequest(
                companyId,
                "InventoryBalance",
                balance.getId(),
                auditAction,
                Map.of(
                        "warehouseId", command.warehouseId(),
                        "productVariantId", command.productVariantId(),
                        "acceptedQuantity", acceptedQty,
                        "damagedQuantity", damagedQty,
                        "quarantinedQuantity", quarantinedQty,
                        "quantity", totalQty,
                        "movementId", movement.getId()
                )
        ));
        auditEventPublisher.record(AuditEventRequest.success(
                companyId,
                command.actorUserId(),
                command.actorType() != null ? command.actorType() : "INTERNAL_USER",
                auditAction,
                "InventoryMovement",
                movement.getId(),
                null,
                Map.of(
                        "warehouseId", command.warehouseId(),
                        "variantId", command.productVariantId(),
                        "acceptedQuantity", acceptedQty,
                        "damagedQuantity", damagedQty,
                        "quarantinedQuantity", quarantinedQty
                ),
                command.ipAddress()
        ));
        return helper.toMovementView(movement, includeCost);
    }

    @Transactional
    ReservationView reserveStock(ReserveStockCommand command) {
        UUID companyId = command.companyId();
        companyManagementPort.requireActiveCompany(companyId);
        tenantContextPort.applyTransactionTenantContext(companyId);

        ReservationReferenceType refType = parseReferenceType(command.referenceType());
        String refCode = command.reservationReference().trim();
        if (reservationRepository.existsByCompanyIdAndReferenceTypeAndReservationReferenceAndStatusIn(
                companyId, refType, refCode, Set.of(ReservationStatus.ACTIVE, ReservationStatus.PARTIALLY_FULFILLED))) {
            throw new ConflictException(
                    "DUPLICATE_RESERVATION_REFERENCE",
                    "An active reservation already exists for reference " + refCode
            );
        }

        InventoryPolicySnapshot policySnapshot = companyManagementPort.getInventoryPolicyForCompany(companyId);
        String policy = command.reservationPolicy() != null && !command.reservationPolicy().isBlank()
                ? command.reservationPolicy().trim().toUpperCase(Locale.ROOT)
                : policySnapshot.defaultReservationPolicy();
        Instant now = Instant.now();
        Instant expiresAt = command.expiresAt();
        if (expiresAt == null && "ONLINE_TIMED_EXPIRY".equals(policy)) {
            expiresAt = now.plus(policySnapshot.onlineReservationDurationMinutes(), ChronoUnit.MINUTES);
        }

        Map<UUID, TrackingConfigurationSummary> trackingByVariant = new LinkedHashMap<>();
        List<WarehouseVariantKey> lockKeys = new ArrayList<>();
        for (ReservationLineInput line : command.lines()) {
            warehouseLookupPort.requireActiveWarehouse(companyId, line.warehouseId());
            catalogLookupPort.requireActiveVariant(companyId, line.productVariantId());
            trackingByVariant.computeIfAbsent(
                    line.productVariantId(),
                    vid -> catalogLookupPort.requireTrackingConfiguration(companyId, vid)
            );
            lockKeys.add(new WarehouseVariantKey(line.warehouseId(), line.productVariantId()));
        }

        Map<WarehouseVariantKey, InventoryBalanceEntity> lockedBalances =
                helper.lockBalancesInDeterministicOrder(companyId, lockKeys);

        StockReservationEntity reservation = reservationRepository.saveAndFlush(new StockReservationEntity(
                companyId,
                refCode,
                refType,
                command.referenceId(),
                policy,
                expiresAt
        ));

        LocalDate today = helper.todayUtc();
        List<StockReservationItemEntity> createdItems = new ArrayList<>();

        for (ReservationLineInput line : command.lines()) {
            TrackingConfigurationSummary tracking = trackingByVariant.get(line.productVariantId());
            BigDecimal qty = MoneyConstants.normalizeStorageAmount(line.quantity());
            List<String> requestedSerials = helper.normalizeAndValidateSerials(tracking, qty, line.serialNumbers(), false);

            InventoryBalanceEntity balance = lockedBalances.get(
                    new WarehouseVariantKey(line.warehouseId(), line.productVariantId()));
            BigDecimal beforeOnHand = balance.getOnHandQuantity();
            BigDecimal beforeReserved = balance.getReservedQuantity();
            boolean batchOrExpiry = tracking.batchTrackingEnabled() || tracking.expiryTrackingEnabled();
            BigDecimal nonExpiredEligible = helper.computeNonExpiredEligible(companyId, balance, batchOrExpiry, today);

            balance.reserve(qty, nonExpiredEligible);
            balanceRepository.save(balance);

            if (tracking.serialTrackingEnabled()) {
                List<InventorySerialItemEntity> reservedSerials = reserveSerialItems(
                        companyId,
                        line.warehouseId(),
                        line.productVariantId(),
                        line.batchId(),
                        qty.intValueExact(),
                        requestedSerials,
                        reservation.getId(),
                        today
                );
                if (tracking.batchTrackingEnabled()) {
                    reserveBatchesForSerialsOrFefo(
                            companyId, line, reservedSerials, reservation.getId(), createdItems, today
                    );
                } else {
                    List<String> serialStrings = reservedSerials.stream()
                            .map(InventorySerialItemEntity::getSerialNumber)
                            .toList();
                    createdItems.add(reservationItemRepository.save(new StockReservationItemEntity(
                            companyId,
                            reservation.getId(),
                            line.warehouseId(),
                            line.productVariantId(),
                            null,
                            qty,
                            helper.serializeSerials(serialStrings)
                    )));
                }
            } else if (tracking.batchTrackingEnabled()) {
                reserveAcrossBatches(companyId, line, reservation.getId(), List.of(), createdItems, today);
            } else {
                createdItems.add(reservationItemRepository.save(new StockReservationItemEntity(
                        companyId,
                        reservation.getId(),
                        line.warehouseId(),
                        line.productVariantId(),
                        null,
                        qty,
                        null
                )));
            }

            helper.recordMovement(
                    companyId,
                    line.warehouseId(),
                    line.productVariantId(),
                    MovementType.RESERVATION,
                    qty,
                    beforeOnHand,
                    balance.getOnHandQuantity(),
                    beforeReserved,
                    balance.getReservedQuantity(),
                    null,
                    null,
                    MoneyConstants.DEFAULT_CURRENCY_CODE,
                    line.batchId(),
                    null,
                    null,
                    requestedSerials,
                    refType.name(),
                    reservation.getId(),
                    refCode,
                    "Stock reservation",
                    command.actorUserId(),
                    command.actorType(),
                    now
            );
        }

        outboxEventPublisher.publish(new OutboxEventRequest(
                companyId,
                "StockReservation",
                reservation.getId(),
                "INVENTORY_STOCK_RESERVED",
                Map.of("reservationId", reservation.getId(), "reference", refCode)
        ));
        auditEventPublisher.record(AuditEventRequest.success(
                companyId,
                command.actorUserId(),
                command.actorType() != null ? command.actorType() : "INTERNAL_USER",
                "INVENTORY_STOCK_RESERVED",
                "StockReservation",
                reservation.getId(),
                null,
                Map.of("reservationReference", refCode, "lineCount", createdItems.size()),
                command.ipAddress()
        ));

        return helper.toReservationView(reservation, createdItems);
    }

    @Transactional
    ReservationView releaseReservation(
            UUID companyId,
            UUID reservationId,
            String reason,
            UUID actorUserId,
            String actorType,
            String ipAddress
    ) {
        companyManagementPort.requireActiveCompany(companyId);
        tenantContextPort.applyTransactionTenantContext(companyId);
        StockReservationEntity reservation = reservationRepository.findByIdAndCompanyIdForUpdate(reservationId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("StockReservation", reservationId));

        Instant now = Instant.now();
        String releaseReason = helper.trimToNull(reason) != null ? reason.trim() : "Manual reservation release";
        reservation.markReleased(releaseReason, now);
        return releaseReservationItemsInternal(companyId, reservation, releaseReason, actorUserId, actorType, ipAddress, now);
    }

    @Transactional
    int expireStaleReservations(UUID companyId, UUID actorUserId, String actorType) {
        return expireStaleReservationsInternal(companyId, actorUserId, actorType, false).size();
    }

    @Transactional
    List<UUID> expireStaleOrderReservations(UUID companyId, UUID actorUserId, String actorType) {
        return expireStaleReservationsInternal(companyId, actorUserId, actorType, true);
    }

    @Transactional(readOnly = true)
    Optional<ReservationView> findReservation(UUID companyId, UUID reservationId) {
        tenantContextPort.applyTransactionTenantContext(companyId);
        return reservationRepository.findByIdAndCompanyId(reservationId, companyId)
                .map(r -> helper.toReservationView(
                        r,
                        reservationItemRepository.findAllByCompanyIdAndReservationIdOrderByCreatedAtAsc(companyId, r.getId())
                ));
    }

    private List<UUID> expireStaleReservationsInternal(
            UUID companyId,
            UUID actorUserId,
            String actorType,
            boolean onlySalesOrders
    ) {
        companyManagementPort.requireActiveCompany(companyId);
        tenantContextPort.applyTransactionTenantContext(companyId);
        Instant now = Instant.now();
        List<StockReservationEntity> expiredList = reservationRepository.findExpiredForUpdate(
                companyId,
                Set.of(ReservationStatus.ACTIVE, ReservationStatus.PARTIALLY_FULFILLED),
                now
        );
        List<UUID> expiredOrderIds = new ArrayList<>();
        for (StockReservationEntity reservation : expiredList) {
            reservation.markExpired(now);
            releaseReservationItemsInternal(
                    companyId, reservation, "Reservation expired", actorUserId, actorType, null, now
            );
            if (!onlySalesOrders || reservation.getReferenceType() == ReservationReferenceType.SALES_ORDER) {
                if (reservation.getReferenceId() != null) {
                    expiredOrderIds.add(reservation.getReferenceId());
                } else if (!onlySalesOrders) {
                    expiredOrderIds.add(reservation.getId());
                }
            } else if (!onlySalesOrders) {
                expiredOrderIds.add(reservation.getId());
            }
        }
        return expiredOrderIds;
    }

    @Transactional
    MovementView dispatchStock(DispatchStockCommand command) {
        UUID companyId = command.companyId();
        CompanyView company = companyManagementPort.requireActiveCompany(companyId);
        tenantContextPort.applyTransactionTenantContext(companyId);
        warehouseLookupPort.requireActiveWarehouse(companyId, command.warehouseId());
        catalogLookupPort.requireVariant(companyId, command.productVariantId());
        TrackingConfigurationSummary tracking = catalogLookupPort.requireTrackingConfiguration(
                companyId, command.productVariantId());

        BigDecimal qty = MoneyConstants.normalizeStorageAmount(command.quantity());
        if (qty == null || qty.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessRuleException("INVALID_QUANTITY", "Dispatch quantity must be greater than zero");
        }
        List<String> requestedSerials = helper.normalizeAndValidateSerials(tracking, qty, command.serialNumbers(), false);
        LocalDate today = helper.todayUtc();

        StockReservationEntity reservation = null;
        List<StockReservationItemEntity> reservationItems = List.of();
        if (command.reservationId() != null) {
            reservation = reservationRepository.findByIdAndCompanyIdForUpdate(command.reservationId(), companyId)
                    .orElseThrow(() -> new ResourceNotFoundException("StockReservation", command.reservationId()));
            if (reservation.getStatus() != ReservationStatus.ACTIVE
                    && reservation.getStatus() != ReservationStatus.PARTIALLY_FULFILLED) {
                throw new BusinessRuleException(
                        "RESERVATION_NOT_ACTIVE",
                        "Cannot dispatch against reservation in status " + reservation.getStatus()
                );
            }
            reservationItems = reservationItemRepository.findAllByCompanyIdAndReservationIdOrderByCreatedAtAsc(
                    companyId, reservation.getId());
        }

        InventoryBalanceEntity balance = helper.lockAndGetOrCreateBalance(
                companyId, command.warehouseId(), command.productVariantId());
        BigDecimal beforeOnHand = balance.getOnHandQuantity();
        BigDecimal beforeReserved = balance.getReservedQuantity();
        boolean batchOrExpiry = tracking.batchTrackingEnabled() || tracking.expiryTrackingEnabled();
        BigDecimal nonExpiredEligible = helper.computeNonExpiredEligible(companyId, balance, batchOrExpiry, today);

        BigDecimal fromReserved = reservation != null ? qty : BigDecimal.ZERO;
        balance.dispatchWithReservation(qty, fromReserved, nonExpiredEligible);
        balanceRepository.save(balance);

        UUID consumedBatchId = command.batchId();
        String consumedBatchNumber = null;
        LocalDate consumedExpiryDate = null;

        if (reservation != null) {
            InventoryBatchEntity primaryReservedBatch = consumeReservationItemsForDispatch(
                    companyId,
                    reservation,
                    reservationItems,
                    command.warehouseId(),
                    command.productVariantId(),
                    command.batchId(),
                    qty,
                    today
            );
            if (primaryReservedBatch != null) {
                consumedBatchId = primaryReservedBatch.getId();
                consumedBatchNumber = primaryReservedBatch.getBatchNumber();
                consumedExpiryDate = primaryReservedBatch.getExpiryDate();
            }
        } else if (tracking.batchTrackingEnabled()) {
            InventoryBatchEntity primaryBatch = consumeBatchesForUnreservedDispatch(
                    companyId, command.warehouseId(), command.productVariantId(), command.batchId(), qty, today
            );
            consumedBatchId = primaryBatch.getId();
            consumedBatchNumber = primaryBatch.getBatchNumber();
            consumedExpiryDate = primaryBatch.getExpiryDate();
        }

        List<String> dispatchedSerials = List.of();
        UUID preferredLayerId = null;
        if (tracking.serialTrackingEnabled()) {
            List<InventorySerialItemEntity> serialEntities = consumeSerialsForDispatch(
                    companyId,
                    command.warehouseId(),
                    command.productVariantId(),
                    reservation != null ? reservation.getId() : null,
                    command.batchId(),
                    qty.intValueExact(),
                    requestedSerials
            );
            dispatchedSerials = serialEntities.stream().map(InventorySerialItemEntity::getSerialNumber).toList();
            if (serialEntities.size() == 1) {
                preferredLayerId = serialEntities.getFirst().getCostLayerId();
            }
        }

        Instant now = Instant.now();
        FifoConsumptionResult fifo = costingPort.consumeFifo(new ConsumeFifoCommand(
                companyId,
                command.warehouseId(),
                command.productVariantId(),
                consumedBatchId,
                preferredLayerId,
                qty,
                "FIFO_CONSUMPTION",
                null,
                command.referenceType() != null ? command.referenceType() : "DISPATCH",
                command.referenceId(),
                now
        ));

        InventoryMovementEntity movement = helper.recordMovement(
                companyId,
                command.warehouseId(),
                command.productVariantId(),
                MovementType.DISPATCH,
                qty,
                beforeOnHand,
                balance.getOnHandQuantity(),
                beforeReserved,
                balance.getReservedQuantity(),
                fifo.weightedAverageUnitCost(),
                fifo.totalCost(),
                company.defaultCurrency(),
                consumedBatchId,
                consumedBatchNumber,
                consumedExpiryDate,
                dispatchedSerials,
                command.referenceType() != null ? command.referenceType() : "DISPATCH",
                command.referenceId(),
                helper.trimToNull(command.referenceCode()),
                helper.trimToNull(command.reason()),
                command.actorUserId(),
                command.actorType(),
                now
        );

        outboxEventPublisher.publish(new OutboxEventRequest(
                companyId,
                "InventoryBalance",
                balance.getId(),
                "INVENTORY_STOCK_DISPATCHED",
                Map.of(
                        "warehouseId", command.warehouseId(),
                        "productVariantId", command.productVariantId(),
                        "quantity", qty,
                        "totalCost", fifo.totalCost(),
                        "movementId", movement.getId()
                )
        ));
        return helper.toMovementView(movement);
    }

    @Transactional(readOnly = true)
    AvailabilityView checkAvailability(UUID companyId, UUID warehouseId, UUID productVariantId) {
        tenantContextPort.applyTransactionTenantContext(companyId);
        warehouseLookupPort.requireWarehouse(companyId, warehouseId);
        catalogLookupPort.requireVariant(companyId, productVariantId);
        TrackingConfigurationSummary tracking = catalogLookupPort.requireTrackingConfiguration(
                companyId, productVariantId);
        InventoryBalanceEntity balance = balanceRepository
                .findByCompanyIdAndWarehouseIdAndProductVariantId(companyId, warehouseId, productVariantId)
                .orElse(null);
        return helper.toAvailabilityView(
                companyId,
                warehouseId,
                productVariantId,
                balance,
                tracking.batchTrackingEnabled() || tracking.expiryTrackingEnabled(),
                tracking.expiryTrackingEnabled(),
                helper.todayUtc()
        );
    }

    @Transactional(readOnly = true)
    Optional<OriginalDispatchCostView> findOriginalDispatchCost(
            UUID companyId,
            UUID salesOrderId,
            UUID warehouseId,
            UUID productVariantId
    ) {
        tenantContextPort.applyTransactionTenantContext(companyId);
        List<InventoryMovementEntity> dispatches =
                movementRepository.findAllByCompanyIdAndWarehouseIdAndProductVariantIdAndMovementTypeAndReferenceTypeAndReferenceId(
                        companyId,
                        warehouseId,
                        productVariantId,
                        MovementType.DISPATCH,
                        "SALES_ORDER",
                        salesOrderId
                );
        BigDecimal totalQuantity = BigDecimal.ZERO;
        BigDecimal totalCost = BigDecimal.ZERO;
        String currency = null;
        for (InventoryMovementEntity movement : dispatches) {
            if (movement.getQuantity() == null) {
                continue;
            }
            totalQuantity = totalQuantity.add(movement.getQuantity());
            if (movement.getTotalCost() != null) {
                totalCost = totalCost.add(movement.getTotalCost());
            }
            if (currency == null) {
                currency = movement.getCurrency();
            }
        }
        if (totalQuantity.compareTo(BigDecimal.ZERO) <= 0) {
            return Optional.empty();
        }
        BigDecimal unitCost = totalCost.divide(totalQuantity, MoneyConstants.DATABASE_SCALE, RoundingMode.HALF_UP);
        UUID originCostLayerId = costingPort.findSingleConsumedCostLayerId(
                companyId,
                warehouseId,
                productVariantId,
                "SALES_ORDER",
                salesOrderId
        ).orElse(null);
        return Optional.of(new OriginalDispatchCostView(
                companyId,
                salesOrderId,
                warehouseId,
                productVariantId,
                MoneyConstants.normalizeStorageAmount(totalQuantity),
                MoneyConstants.normalizeStorageAmount(totalCost),
                MoneyConstants.normalizeStorageAmount(unitCost),
                currency != null ? currency : MoneyConstants.DEFAULT_CURRENCY_CODE,
                originCostLayerId
        ));
    }

    private ReservationView releaseReservationItemsInternal(
            UUID companyId,
            StockReservationEntity reservation,
            String reason,
            UUID actorUserId,
            String actorType,
            String ipAddress,
            Instant now
    ) {
        reservationRepository.save(reservation);
        List<StockReservationItemEntity> items = reservationItemRepository
                .findAllByCompanyIdAndReservationIdOrderByCreatedAtAsc(companyId, reservation.getId());

        List<WarehouseVariantKey> lockKeys = items.stream()
                .map(i -> new WarehouseVariantKey(i.getWarehouseId(), i.getProductVariantId()))
                .toList();
        Map<WarehouseVariantKey, InventoryBalanceEntity> balances =
                helper.lockBalancesInDeterministicOrder(companyId, lockKeys);

        for (StockReservationItemEntity item : items) {
            BigDecimal releasedQty = item.releaseRemaining();
            if (releasedQty.compareTo(BigDecimal.ZERO) <= 0) {
                continue;
            }
            InventoryBalanceEntity balance = balances.get(
                    new WarehouseVariantKey(item.getWarehouseId(), item.getProductVariantId()));
            BigDecimal beforeOnHand = balance.getOnHandQuantity();
            BigDecimal beforeReserved = balance.getReservedQuantity();
            balance.releaseReservation(releasedQty);
            balanceRepository.save(balance);

            if (item.getBatchId() != null) {
                InventoryBatchEntity batch = batchRepository.findByIdForUpdate(
                        item.getBatchId(), companyId, item.getWarehouseId(), item.getProductVariantId()
                ).orElseThrow(() -> new ResourceNotFoundException("InventoryBatch", item.getBatchId()));
                batch.releaseReservation(releasedQty);
                batchRepository.save(batch);
            }

            reservationItemRepository.save(item);
            helper.recordMovement(
                    companyId,
                    item.getWarehouseId(),
                    item.getProductVariantId(),
                    MovementType.RESERVATION_RELEASE,
                    releasedQty,
                    beforeOnHand,
                    balance.getOnHandQuantity(),
                    beforeReserved,
                    balance.getReservedQuantity(),
                    null,
                    null,
                    MoneyConstants.DEFAULT_CURRENCY_CODE,
                    item.getBatchId(),
                    null,
                    null,
                    helper.deserializeSerials(item.getSerialNumbersJson()),
                    reservation.getReferenceType().name(),
                    reservation.getId(),
                    reservation.getReservationReference(),
                    reason,
                    actorUserId,
                    actorType,
                    now
            );
        }

        List<InventorySerialItemEntity> serials = serialRepository.findByReservationIdForUpdate(companyId, reservation.getId());
        for (InventorySerialItemEntity serial : serials) {
            serial.releaseReservation();
        }
        if (!serials.isEmpty()) {
            serialRepository.saveAll(serials);
        }

        outboxEventPublisher.publish(new OutboxEventRequest(
                companyId,
                "StockReservation",
                reservation.getId(),
                "INVENTORY_RESERVATION_RELEASED",
                Map.of("reservationId", reservation.getId(), "status", reservation.getStatus().name())
        ));
        auditEventPublisher.record(AuditEventRequest.success(
                companyId,
                actorUserId,
                actorType != null ? actorType : "INTERNAL_USER",
                "INVENTORY_RESERVATION_RELEASED",
                "StockReservation",
                reservation.getId(),
                null,
                Map.of("status", reservation.getStatus().name(), "reason", reason),
                ipAddress
        ));
        return helper.toReservationView(reservation, items);
    }

    private InventoryBatchEntity resolveOrCreateBatchForReceipt(
            UUID companyId,
            UUID warehouseId,
            UUID variantId,
            String rawBatchNumber,
            LocalDate manufactureDate,
            LocalDate expiryDate,
            BigDecimal acceptedQty,
            BigDecimal damagedQty,
            BigDecimal quarantinedQty,
            LocalDate today
    ) {
        String batchNumber = rawBatchNumber.trim();
        InventoryBatchEntity batch = batchRepository
                .findByCompanyIdAndWarehouseIdAndProductVariantIdAndBatchNumberIgnoreCase(
                        companyId, warehouseId, variantId, batchNumber)
                .orElse(null);

        if (batch == null) {
            batch = new InventoryBatchEntity(companyId, warehouseId, variantId, batchNumber, manufactureDate, expiryDate);
        } else {
            if (batch.getExpiryDate() != null && expiryDate != null && !batch.getExpiryDate().equals(expiryDate)) {
                throw new BusinessRuleException(
                        "BATCH_EXPIRY_MISMATCH",
                        "Existing batch " + batchNumber + " has a different expiry date: " + batch.getExpiryDate()
                );
            }
            batch.updateDatesIfMissing(manufactureDate, expiryDate);
        }
        batch.receiveInspected(acceptedQty, damagedQty, quarantinedQty, today);
        return batchRepository.save(batch);
    }

    private BigDecimal nonNegativeOrZero(BigDecimal raw, String fieldName) {
        BigDecimal value = MoneyConstants.normalizeStorageAmount(raw != null ? raw : BigDecimal.ZERO);
        if (value.compareTo(BigDecimal.ZERO) < 0) {
            throw new BusinessRuleException("INVALID_QUANTITY", fieldName + " must not be negative");
        }
        return value;
    }

    private List<String> validateNoUnexpectedSerials(TrackingConfigurationSummary tracking, List<String> rawSerials) {
        if (rawSerials == null || rawSerials.stream().noneMatch(s -> s != null && !s.isBlank())) {
            return List.of();
        }
        if (!tracking.serialTrackingEnabled()) {
            throw new BusinessRuleException(
                    "SERIAL_TRACKING_NOT_ENABLED",
                    "Serial numbers are not enabled for product variant " + tracking.productVariantId()
            );
        }
        throw new BusinessRuleException(
                "SERIAL_COUNT_MISMATCH",
                "Expected 0 serial numbers for empty inspection bucket"
        );
    }

    private List<InventorySerialItemEntity> reserveSerialItems(
            UUID companyId,
            UUID warehouseId,
            UUID variantId,
            UUID batchId,
            int count,
            List<String> requestedSerials,
            UUID reservationId,
            LocalDate today
    ) {
        List<InventorySerialItemEntity> selected;
        if (!requestedSerials.isEmpty()) {
            selected = serialRepository.findBySerialNumbersForUpdate(companyId, variantId, requestedSerials);
            if (selected.size() != requestedSerials.size()) {
                throw new BusinessRuleException("SERIAL_NOT_FOUND", "One or more requested serial numbers were not found");
            }
            for (InventorySerialItemEntity item : selected) {
                if (!warehouseId.equals(item.getWarehouseId()) || item.getStatus() != SerialItemStatus.AVAILABLE) {
                    throw new BusinessRuleException(
                            "SERIAL_NOT_AVAILABLE",
                            "Serial " + item.getSerialNumber() + " is not available in warehouse " + warehouseId
                    );
                }
                if (batchId != null && !batchId.equals(item.getBatchId())) {
                    throw new BusinessRuleException(
                            "SERIAL_BATCH_MISMATCH",
                            "Serial " + item.getSerialNumber() + " does not belong to batch " + batchId
                    );
                }
            }
        } else {
            List<InventorySerialItemEntity> candidates = serialRepository
                    .findAllByCompanyIdAndWarehouseIdAndProductVariantIdAndStatus(
                            companyId, warehouseId, variantId, SerialItemStatus.AVAILABLE);
            List<InventorySerialItemEntity> filtered = new ArrayList<>();
            for (InventorySerialItemEntity item : candidates) {
                if (batchId != null && !batchId.equals(item.getBatchId())) {
                    continue;
                }
                if (item.getBatchId() != null) {
                    InventoryBatchEntity b = batchRepository.findById(item.getBatchId()).orElse(null);
                    if (b != null && (b.getStatus() != BatchStatus.ACTIVE || b.isExpired(today))) {
                        continue;
                    }
                }
                filtered.add(item);
                if (filtered.size() == count) {
                    break;
                }
            }
            if (filtered.size() < count) {
                throw new BusinessRuleException(
                        "INSUFFICIENT_AVAILABLE_SERIALS",
                        "Fewer than " + count + " eligible serial items available"
                );
            }
            selected = filtered;
        }

        for (InventorySerialItemEntity item : selected) {
            item.markReserved(reservationId);
        }
        return serialRepository.saveAll(selected);
    }

    private void reserveBatchesForSerialsOrFefo(
            UUID companyId,
            ReservationLineInput line,
            List<InventorySerialItemEntity> reservedSerials,
            UUID reservationId,
            List<StockReservationItemEntity> createdItems,
            LocalDate today
    ) {
        Map<UUID, List<String>> serialsByBatch = new LinkedHashMap<>();
        for (InventorySerialItemEntity s : reservedSerials) {
            if (s.getBatchId() == null) {
                throw new BusinessRuleException("SERIAL_MISSING_BATCH", "Batch-tracked serial lacks batch assignment");
            }
            serialsByBatch.computeIfAbsent(s.getBatchId(), ignored -> new ArrayList<>()).add(s.getSerialNumber());
        }
        for (Map.Entry<UUID, List<String>> entry : serialsByBatch.entrySet()) {
            InventoryBatchEntity batch = batchRepository.findByIdForUpdate(
                    entry.getKey(), companyId, line.warehouseId(), line.productVariantId()
            ).orElseThrow(() -> new ResourceNotFoundException("InventoryBatch", entry.getKey()));
            BigDecimal batchQty = MoneyConstants.normalizeStorageAmount(BigDecimal.valueOf(entry.getValue().size()));
            batch.reserve(batchQty, today);
            batchRepository.save(batch);
            createdItems.add(reservationItemRepository.save(new StockReservationItemEntity(
                    companyId,
                    reservationId,
                    line.warehouseId(),
                    line.productVariantId(),
                    batch.getId(),
                    batchQty,
                    helper.serializeSerials(entry.getValue())
            )));
        }
    }

    private void reserveAcrossBatches(
            UUID companyId,
            ReservationLineInput line,
            UUID reservationId,
            List<String> serials,
            List<StockReservationItemEntity> createdItems,
            LocalDate today
    ) {
        BigDecimal remaining = MoneyConstants.normalizeStorageAmount(line.quantity());
        if (line.batchId() != null) {
            InventoryBatchEntity batch = batchRepository.findByIdForUpdate(
                    line.batchId(), companyId, line.warehouseId(), line.productVariantId()
            ).orElseThrow(() -> new ResourceNotFoundException("InventoryBatch", line.batchId()));
            batch.reserve(remaining, today);
            batchRepository.save(batch);
            createdItems.add(reservationItemRepository.save(new StockReservationItemEntity(
                    companyId,
                    reservationId,
                    line.warehouseId(),
                    line.productVariantId(),
                    batch.getId(),
                    remaining,
                    helper.serializeSerials(serials)
            )));
            return;
        }

        List<InventoryBatchEntity> ordered = batchRepository.findAllForUpdateOrderedByExpiry(
                companyId, line.warehouseId(), line.productVariantId());
        for (InventoryBatchEntity batch : ordered) {
            if (remaining.compareTo(BigDecimal.ZERO) <= 0) {
                break;
            }
            BigDecimal avail = batch.availableQuantity(today);
            if (avail.compareTo(BigDecimal.ZERO) <= 0) {
                continue;
            }
            BigDecimal take = avail.min(remaining);
            batch.reserve(take, today);
            batchRepository.save(batch);
            createdItems.add(reservationItemRepository.save(new StockReservationItemEntity(
                    companyId,
                    reservationId,
                    line.warehouseId(),
                    line.productVariantId(),
                    batch.getId(),
                    take,
                    null
            )));
            remaining = MoneyConstants.normalizeStorageAmount(remaining.subtract(take));
        }
        if (remaining.compareTo(BigDecimal.ZERO) > 0) {
            throw new BusinessRuleException(
                    "INSUFFICIENT_BATCH_STOCK",
                    "Insufficient eligible batch stock for variant " + line.productVariantId()
            );
        }
    }

    private InventoryBatchEntity consumeReservationItemsForDispatch(
            UUID companyId,
            StockReservationEntity reservation,
            List<StockReservationItemEntity> reservationItems,
            UUID warehouseId,
            UUID variantId,
            UUID batchId,
            BigDecimal qty,
            LocalDate today
    ) {
        BigDecimal remaining = MoneyConstants.normalizeStorageAmount(qty);
        InventoryBatchEntity firstBatch = null;
        for (StockReservationItemEntity item : reservationItems) {
            if (remaining.compareTo(BigDecimal.ZERO) <= 0) {
                break;
            }
            if (!item.getWarehouseId().equals(warehouseId) || !item.getProductVariantId().equals(variantId)) {
                continue;
            }
            if (batchId != null && item.getBatchId() != null && !batchId.equals(item.getBatchId())) {
                continue;
            }
            BigDecimal itemRem = item.remainingReservedQuantity();
            if (itemRem.compareTo(BigDecimal.ZERO) <= 0) {
                continue;
            }
            BigDecimal take = itemRem.min(remaining);
            item.consumeForFulfillment(take);
            reservationItemRepository.save(item);
            if (item.getBatchId() != null) {
                InventoryBatchEntity batch = batchRepository.findByIdForUpdate(
                        item.getBatchId(), companyId, warehouseId, variantId
                ).orElseThrow(() -> new ResourceNotFoundException("InventoryBatch", item.getBatchId()));
                batch.dispatchReservedOrAvailable(take, take, today);
                InventoryBatchEntity savedBatch = batchRepository.save(batch);
                if (firstBatch == null) {
                    firstBatch = savedBatch;
                }
            }
            remaining = MoneyConstants.normalizeStorageAmount(remaining.subtract(take));
        }
        if (remaining.compareTo(BigDecimal.ZERO) > 0) {
            throw new BusinessRuleException(
                    "RESERVATION_QUANTITY_EXCEEDED",
                    "Dispatch quantity exceeds remaining reserved quantity on reservation " + reservation.getId()
            );
        }
        boolean allFulfilled = reservationItems.stream()
                .allMatch(i -> i.remainingReservedQuantity().compareTo(BigDecimal.ZERO) == 0);
        reservation.updateFulfillmentProgress(allFulfilled);
        reservationRepository.save(reservation);
        return firstBatch;
    }

    @Transactional(readOnly = true)
    Optional<UUID> findBatchIdByNumber(
            UUID companyId,
            UUID warehouseId,
            UUID productVariantId,
            String batchNumber
    ) {
        String trimmed = helper.trimToNull(batchNumber);
        if (trimmed == null) {
            return Optional.empty();
        }
        tenantContextPort.applyTransactionTenantContext(companyId);
        return batchRepository
                .findByCompanyIdAndWarehouseIdAndProductVariantIdAndBatchNumberIgnoreCase(
                        companyId, warehouseId, productVariantId, trimmed)
                .map(InventoryBatchEntity::getId);
    }

    private InventoryBatchEntity consumeBatchesForUnreservedDispatch(
            UUID companyId,
            UUID warehouseId,
            UUID variantId,
            UUID batchId,
            BigDecimal qty,
            LocalDate today
    ) {
        if (batchId != null) {
            InventoryBatchEntity batch = batchRepository.findByIdForUpdate(batchId, companyId, warehouseId, variantId)
                    .orElseThrow(() -> new ResourceNotFoundException("InventoryBatch", batchId));
            batch.dispatchReservedOrAvailable(qty, BigDecimal.ZERO, today);
            return batchRepository.save(batch);
        }
        BigDecimal remaining = MoneyConstants.normalizeStorageAmount(qty);
        InventoryBatchEntity firstBatch = null;
        for (InventoryBatchEntity batch : batchRepository.findAllForUpdateOrderedByExpiry(companyId, warehouseId, variantId)) {
            if (remaining.compareTo(BigDecimal.ZERO) <= 0) {
                break;
            }
            BigDecimal avail = batch.availableQuantity(today);
            if (avail.compareTo(BigDecimal.ZERO) <= 0) {
                continue;
            }
            BigDecimal take = avail.min(remaining);
            batch.dispatchReservedOrAvailable(take, BigDecimal.ZERO, today);
            InventoryBatchEntity saved = batchRepository.save(batch);
            if (firstBatch == null) {
                firstBatch = saved;
            }
            remaining = MoneyConstants.normalizeStorageAmount(remaining.subtract(take));
        }
        if (remaining.compareTo(BigDecimal.ZERO) > 0) {
            throw new BusinessRuleException("INSUFFICIENT_BATCH_STOCK", "Insufficient eligible batch stock for dispatch");
        }
        return firstBatch;
    }

    private List<InventorySerialItemEntity> consumeSerialsForDispatch(
            UUID companyId,
            UUID warehouseId,
            UUID variantId,
            UUID reservationId,
            UUID batchId,
            int count,
            List<String> requestedSerials
    ) {
        List<InventorySerialItemEntity> selected;
        if (!requestedSerials.isEmpty()) {
            selected = serialRepository.findBySerialNumbersForUpdate(companyId, variantId, requestedSerials);
            if (selected.size() != requestedSerials.size()) {
                throw new BusinessRuleException("SERIAL_NOT_FOUND", "One or more requested serial numbers were not found");
            }
            for (InventorySerialItemEntity s : selected) {
                boolean validStatus = reservationId != null
                        ? (s.getStatus() == SerialItemStatus.RESERVED && reservationId.equals(s.getReservationId()))
                        : (s.getStatus() == SerialItemStatus.AVAILABLE);
                if (!warehouseId.equals(s.getWarehouseId()) || !validStatus) {
                    throw new BusinessRuleException(
                            "SERIAL_NOT_DISPATCHABLE",
                            "Serial " + s.getSerialNumber() + " cannot be dispatched"
                    );
                }
                if (batchId != null && !batchId.equals(s.getBatchId())) {
                    throw new BusinessRuleException("SERIAL_BATCH_MISMATCH", "Serial batch mismatch");
                }
            }
        } else if (reservationId != null) {
            selected = serialRepository.findByReservationIdForUpdate(companyId, reservationId).stream()
                    .filter(s -> s.getWarehouseId().equals(warehouseId) && s.getProductVariantId().equals(variantId))
                    .limit(count)
                    .toList();
            if (selected.size() < count) {
                throw new BusinessRuleException("INSUFFICIENT_RESERVED_SERIALS", "Insufficient reserved serials");
            }
        } else {
            selected = serialRepository.findAllByCompanyIdAndWarehouseIdAndProductVariantIdAndStatus(
                    companyId, warehouseId, variantId, SerialItemStatus.AVAILABLE).stream()
                    .filter(s -> batchId == null || batchId.equals(s.getBatchId()))
                    .limit(count)
                    .toList();
            if (selected.size() < count) {
                throw new BusinessRuleException("INSUFFICIENT_AVAILABLE_SERIALS", "Insufficient available serials");
            }
        }
        for (InventorySerialItemEntity s : selected) {
            s.markDispatched();
        }
        return serialRepository.saveAll(selected);
    }

    private void applyReceiptSerialItems(
            UUID companyId,
            UUID warehouseId,
            UUID variantId,
            UUID batchId,
            UUID costLayerId,
            List<String> allSerials,
            List<String> acceptedSerials,
            List<String> damagedSerials,
            List<String> quarantinedSerials,
            boolean allowDispatchedSerialReentry
    ) {
        Map<String, InventorySerialItemEntity> existingBySerial = allowDispatchedSerialReentry
                ? serialRepository.findBySerialNumbersForUpdate(companyId, variantId, allSerials).stream()
                        .collect(Collectors.toMap(InventorySerialItemEntity::getSerialNumber, Function.identity()))
                : Map.of();

        if (!allowDispatchedSerialReentry
                && serialRepository.existsByCompanyIdAndProductVariantIdAndSerialNumberIn(
                        companyId, variantId, allSerials)) {
            throw new ConflictException(
                    "DUPLICATE_SERIAL_NUMBER",
                    "One or more serial numbers already exist for this product variant"
            );
        }

        List<InventorySerialItemEntity> items = new ArrayList<>(allSerials.size());
        addReceiptSerialBucket(items, existingBySerial, companyId, warehouseId, variantId, batchId, costLayerId,
                acceptedSerials, SerialItemStatus.AVAILABLE);
        addReceiptSerialBucket(items, existingBySerial, companyId, warehouseId, variantId, batchId, costLayerId,
                damagedSerials, SerialItemStatus.DAMAGED);
        addReceiptSerialBucket(items, existingBySerial, companyId, warehouseId, variantId, batchId, costLayerId,
                quarantinedSerials, SerialItemStatus.QUARANTINED);
        serialRepository.saveAll(items);
    }

    private void addReceiptSerialBucket(
            List<InventorySerialItemEntity> target,
            Map<String, InventorySerialItemEntity> existingBySerial,
            UUID companyId,
            UUID warehouseId,
            UUID variantId,
            UUID batchId,
            UUID costLayerId,
            List<String> serials,
            SerialItemStatus targetStatus
    ) {
        for (String sn : serials) {
            InventorySerialItemEntity existing = existingBySerial.get(sn);
            if (existing != null) {
                if (existing.getStatus() != SerialItemStatus.DISPATCHED) {
                    throw new ConflictException(
                            "DUPLICATE_SERIAL_NUMBER",
                            "Serial number " + sn + " already exists in inventory with status " + existing.getStatus()
                    );
                }
                existing.returnToWarehouse(warehouseId, batchId, costLayerId, targetStatus);
                target.add(existing);
                continue;
            }
            InventorySerialItemEntity item = new InventorySerialItemEntity(
                    companyId, warehouseId, variantId, batchId, sn, costLayerId);
            if (targetStatus == SerialItemStatus.DAMAGED) {
                item.markDamaged();
            } else if (targetStatus == SerialItemStatus.QUARANTINED) {
                item.markQuarantined();
            }
            target.add(item);
        }
    }

    private ReservationReferenceType parseReferenceType(String raw) {
        if (raw == null || raw.isBlank()) {
            return ReservationReferenceType.MANUAL;
        }
        try {
            return ReservationReferenceType.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException("INVALID_REFERENCE_TYPE", "Invalid reservation referenceType: " + raw);
        }
    }

    private String resolveCurrency(String rawCurrency, String companyCurrency) {
        if (!MoneyConstants.DEFAULT_CURRENCY_CODE.equalsIgnoreCase(companyCurrency)) {
            throw new BusinessRuleException(
                    "UNSUPPORTED_CURRENCY",
                    "Only ETB currency is supported; company default currency is " + companyCurrency
            );
        }
        String trimmed = helper.trimToNull(rawCurrency);
        if (trimmed != null && !MoneyConstants.DEFAULT_CURRENCY_CODE.equalsIgnoreCase(trimmed)) {
            throw new BusinessRuleException(
                    "UNSUPPORTED_CURRENCY",
                    "Only ETB currency is supported"
            );
        }
        return MoneyConstants.DEFAULT_CURRENCY_CODE;
    }

    private record InspectedReceiptInput(
            UUID companyId,
            UUID warehouseId,
            UUID productVariantId,
            BigDecimal acceptedQuantity,
            BigDecimal damagedQuantity,
            BigDecimal quarantinedQuantity,
            BigDecimal unitCost,
            String currency,
            String costSourceType,
            String batchNumber,
            LocalDate manufactureDate,
            LocalDate expiryDate,
            List<String> acceptedSerialNumbers,
            List<String> damagedSerialNumbers,
            List<String> quarantinedSerialNumbers,
            String referenceType,
            UUID referenceId,
            String referenceCode,
            String reason,
            UUID actorUserId,
            String actorType,
            String ipAddress
    ) {
    }
}

