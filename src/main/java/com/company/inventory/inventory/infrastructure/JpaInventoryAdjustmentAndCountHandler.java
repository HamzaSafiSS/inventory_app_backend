package com.company.inventory.inventory.infrastructure;

import com.company.inventory.audit.application.AuditEventPublisher;
import com.company.inventory.audit.application.AuditEventRequest;
import com.company.inventory.background.application.OutboxEventPublisher;
import com.company.inventory.background.application.OutboxEventRequest;
import com.company.inventory.catalog.application.CatalogLookupPort;
import com.company.inventory.catalog.application.CatalogLookupPort.TrackingConfigurationSummary;
import com.company.inventory.common.application.security.AuthenticatedPrincipal;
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
import com.company.inventory.inventory.application.InventoryService.CompleteStockCountCommand;
import com.company.inventory.inventory.application.InventoryService.CreateAdjustmentCommand;
import com.company.inventory.inventory.application.InventoryService.CreateStockCountCommand;
import com.company.inventory.inventory.application.InventoryService.StockAdjustmentView;
import com.company.inventory.inventory.application.InventoryService.StockCountLineInput;
import com.company.inventory.inventory.application.InventoryService.StockCountView;
import com.company.inventory.inventory.domain.AdjustmentType;
import com.company.inventory.inventory.domain.InventoryBalanceEntity;
import com.company.inventory.inventory.domain.InventoryBatchEntity;
import com.company.inventory.inventory.domain.InventoryMovementEntity;
import com.company.inventory.inventory.domain.InventorySerialItemEntity;
import com.company.inventory.inventory.domain.MovementType;
import com.company.inventory.inventory.domain.SerialItemStatus;
import com.company.inventory.inventory.domain.StockAdjustmentEntity;
import com.company.inventory.inventory.domain.StockCountEntity;
import com.company.inventory.inventory.domain.StockCountItemEntity;
import com.company.inventory.inventory.domain.StockCountStatus;
import com.company.inventory.inventory.infrastructure.InventorySupportHelper.WarehouseVariantKey;
import com.company.inventory.organization.application.WarehouseLookupPort;
import com.company.inventory.tenant.application.CompanyManagementPort;
import com.company.inventory.tenant.application.CompanyView;
import com.company.inventory.tenant.application.TenantContextPort;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@Component
class JpaInventoryAdjustmentAndCountHandler {

    private final InventoryBalanceRepository balanceRepository;
    private final InventoryBatchRepository batchRepository;
    private final InventorySerialItemRepository serialRepository;
    private final StockAdjustmentRepository adjustmentRepository;
    private final StockCountRepository stockCountRepository;
    private final StockCountItemRepository stockCountItemRepository;
    private final InventorySupportHelper helper;
    private final CostingPort costingPort;
    private final CatalogLookupPort catalogLookupPort;
    private final WarehouseLookupPort warehouseLookupPort;
    private final CompanyManagementPort companyManagementPort;
    private final TenantContextPort tenantContextPort;
    private final OutboxEventPublisher outboxEventPublisher;
    private final AuditEventPublisher auditEventPublisher;

    JpaInventoryAdjustmentAndCountHandler(
            InventoryBalanceRepository balanceRepository,
            InventoryBatchRepository batchRepository,
            InventorySerialItemRepository serialRepository,
            StockAdjustmentRepository adjustmentRepository,
            StockCountRepository stockCountRepository,
            StockCountItemRepository stockCountItemRepository,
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
        this.adjustmentRepository = adjustmentRepository;
        this.stockCountRepository = stockCountRepository;
        this.stockCountItemRepository = stockCountItemRepository;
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
    StockAdjustmentView createAdjustment(
            AuthenticatedPrincipal principal,
            CreateAdjustmentCommand command,
            String ipAddress
    ) {
        UUID companyId = helper.requireCompanyId(principal);
        CompanyView company = companyManagementPort.requireActiveCompany(companyId);
        tenantContextPort.applyTransactionTenantContext(companyId);
        helper.enforceWarehouseAccess(principal, command.warehouseId());
        warehouseLookupPort.requireActiveWarehouse(companyId, command.warehouseId());
        catalogLookupPort.requireVariant(companyId, command.productVariantId());
        TrackingConfigurationSummary tracking = catalogLookupPort.requireTrackingConfiguration(
                companyId, command.productVariantId());

        AdjustmentType type = parseAdjustmentType(command.adjustmentType());
        BigDecimal qty = MoneyConstants.normalizeStorageAmount(command.quantity());
        if (qty == null || qty.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessRuleException("INVALID_QUANTITY", "Adjustment quantity must be greater than zero");
        }
        String sourcePool = normalizeSourcePool(command.sourcePool());
        List<String> serials = helper.normalizeAndValidateSerials(
                tracking, qty, command.serialNumbers(), type == AdjustmentType.INCREASE
        );

        LocalDate today = helper.todayUtc();
        Instant now = Instant.now();
        InventoryBalanceEntity balance = helper.lockAndGetOrCreateBalance(
                companyId, command.warehouseId(), command.productVariantId());
        BigDecimal beforeOnHand = balance.getOnHandQuantity();
        BigDecimal beforeReserved = balance.getReservedQuantity();
        boolean batchOrExpiry = tracking.batchTrackingEnabled() || tracking.expiryTrackingEnabled();
        BigDecimal nonExpiredEligible = helper.computeNonExpiredEligible(companyId, balance, batchOrExpiry, today);

        InventoryBatchEntity batch = null;
        if (tracking.batchTrackingEnabled()) {
            batch = resolveBatchForAdjustment(companyId, command, type, sourcePool, qty, today);
        }

        BigDecimal unitCost = null;
        BigDecimal totalCost = null;
        UUID createdLayerId = null;

        switch (type) {
            case INCREASE -> {
                if (tracking.expiryTrackingEnabled() && command.expiryDate() != null && command.expiryDate().isBefore(today)) {
                    throw new BusinessRuleException("EXPIRED_STOCK_ADJUSTMENT", "Cannot adjust in already expired stock");
                }
                unitCost = resolvePositiveAdjustmentUnitCost(
                        companyId, command.warehouseId(), command.productVariantId(), command.unitCost()
                );
                totalCost = MoneyConstants.normalizeStorageAmount(qty.multiply(unitCost));
                balance.increaseOnHand(qty);
            }
            case DECREASE -> {
                switch (sourcePool) {
                    case "DAMAGED" -> balance.decreaseDamaged(qty);
                    case "QUARANTINED" -> balance.decreaseQuarantined(qty);
                    default -> balance.decreaseEligibleOnHand(qty, nonExpiredEligible);
                }
            }
            case MARK_DAMAGED -> balance.markDamaged(qty, nonExpiredEligible);
            case MARK_QUARANTINED -> balance.markQuarantined(qty, nonExpiredEligible);
            case RESTORE_AVAILABLE -> {
                if (batch != null && batch.isExpired(today)) {
                    throw new BusinessRuleException(
                            "EXPIRED_BATCH_CANNOT_BE_RESTORED",
                            "Expired batch stock cannot be restored to available status"
                    );
                }
                boolean fromDamaged = "DAMAGED".equals(sourcePool)
                        || ("AUTO".equals(sourcePool) && balance.getDamagedQuantity().compareTo(qty) >= 0);
                boolean fromQuarantined = !fromDamaged;
                balance.restoreFromIneligible(qty, fromDamaged, fromQuarantined);
            }
        }
        balanceRepository.save(balance);

        MovementType movementType = switch (type) {
            case INCREASE -> MovementType.ADJUSTMENT_INCREASE;
            case DECREASE -> MovementType.ADJUSTMENT_DECREASE;
            case MARK_DAMAGED -> MovementType.MARK_DAMAGED;
            case MARK_QUARANTINED -> MovementType.MARK_QUARANTINED;
            case RESTORE_AVAILABLE -> MovementType.RESTORE_AVAILABLE;
        };

        InventoryMovementEntity movement = helper.recordMovement(
                companyId,
                command.warehouseId(),
                command.productVariantId(),
                movementType,
                qty,
                beforeOnHand,
                balance.getOnHandQuantity(),
                beforeReserved,
                balance.getReservedQuantity(),
                unitCost,
                totalCost,
                company.defaultCurrency(),
                batch != null ? batch.getId() : null,
                batch != null ? batch.getBatchNumber() : helper.trimToNull(command.batchNumber()),
                batch != null ? batch.getExpiryDate() : command.expiryDate(),
                serials,
                "STOCK_ADJUSTMENT",
                null,
                helper.trimToNull(command.referenceCode()),
                command.reasonCode().trim(),
                principal.principalId(),
                principal.actorType(),
                now
        );

        if (type == AdjustmentType.INCREASE) {
            CostLayerView layer = costingPort.createLayer(new CreateCostLayerCommand(
                    companyId,
                    command.warehouseId(),
                    command.productVariantId(),
                    batch != null ? batch.getId() : null,
                    "ADJUSTMENT_INCREASE",
                    movement.getId(),
                    helper.trimToNull(command.referenceCode()),
                    null,
                    null,
                    movement.getId(),
                    unitCost,
                    company.defaultCurrency(),
                    qty,
                    now,
                    now
            ));
            createdLayerId = layer.id();
        } else if (type == AdjustmentType.DECREASE) {
            FifoConsumptionResult consumed = costingPort.consumeFifo(new ConsumeFifoCommand(
                    companyId,
                    command.warehouseId(),
                    command.productVariantId(),
                    batch != null ? batch.getId() : null,
                    null,
                    qty,
                    "ADJUSTMENT_OUT",
                    movement.getId(),
                    "STOCK_ADJUSTMENT",
                    movement.getId(),
                    now
            ));
            unitCost = consumed.weightedAverageUnitCost();
            totalCost = consumed.totalCost();
        }

        if (tracking.serialTrackingEnabled()) {
            applySerialAdjustment(
                    companyId,
                    command.warehouseId(),
                    command.productVariantId(),
                    batch != null ? batch.getId() : null,
                    type,
                    sourcePool,
                    qty.intValueExact(),
                    serials,
                    createdLayerId
            );
        }

        StockAdjustmentEntity saved = adjustmentRepository.save(new StockAdjustmentEntity(
                companyId,
                command.warehouseId(),
                command.productVariantId(),
                batch != null ? batch.getId() : null,
                type,
                qty,
                unitCost,
                totalCost,
                company.defaultCurrency(),
                command.reasonCode().trim().toUpperCase(Locale.ROOT),
                helper.trimToNull(command.reasonNotes()),
                helper.trimToNull(command.referenceCode()),
                movement.getId(),
                principal.principalId(),
                now
        ));

        outboxEventPublisher.publish(new OutboxEventRequest(
                companyId,
                "StockAdjustment",
                saved.getId(),
                "INVENTORY_STOCK_ADJUSTED",
                Map.of("adjustmentId", saved.getId(), "type", type.name(), "quantity", qty)
        ));
        auditEventPublisher.record(AuditEventRequest.success(
                companyId,
                principal.principalId(),
                principal.actorType(),
                "INVENTORY_STOCK_ADJUSTED",
                "StockAdjustment",
                saved.getId(),
                null,
                Map.of("warehouseId", command.warehouseId(), "type", type.name(), "reasonCode", saved.getReasonCode()),
                ipAddress
        ));
        return helper.toAdjustmentView(saved, principal.hasPermission("INVENTORY_COST_VIEW"));
    }

    @Transactional
    StockCountView createStockCount(
            AuthenticatedPrincipal principal,
            CreateStockCountCommand command,
            String ipAddress
    ) {
        UUID companyId = helper.requireCompanyId(principal);
        companyManagementPort.requireActiveCompany(companyId);
        tenantContextPort.applyTransactionTenantContext(companyId);
        helper.enforceWarehouseAccess(principal, command.warehouseId());
        warehouseLookupPort.requireActiveWarehouse(companyId, command.warehouseId());

        String countNumber = command.countNumber().trim();
        if (stockCountRepository.existsByCompanyIdAndCountNumberIgnoreCase(companyId, countNumber)) {
            throw new ConflictException("DUPLICATE_COUNT_NUMBER", "Stock count number already exists: " + countNumber);
        }

        StockCountEntity header = stockCountRepository.saveAndFlush(new StockCountEntity(
                companyId,
                command.warehouseId(),
                countNumber,
                helper.trimToNull(command.notes()),
                principal.principalId()
        ));

        List<UUID> variantIds = command.productVariantIds() != null && !command.productVariantIds().isEmpty()
                ? command.productVariantIds().stream().distinct().toList()
                : balanceRepository.findAllByCompanyIdAndWarehouseIdOrderByProductVariantIdAsc(companyId, command.warehouseId())
                        .stream()
                        .map(InventoryBalanceEntity::getProductVariantId)
                        .toList();

        if (variantIds.isEmpty()) {
            throw new BusinessRuleException(
                    "NO_STOCK_ITEMS_TO_COUNT",
                    "Specify at least one productVariantId or initialize stock in this warehouse before counting"
            );
        }

        List<StockCountItemEntity> items = new ArrayList<>();
        for (UUID variantId : variantIds) {
            catalogLookupPort.requireVariant(companyId, variantId);
            TrackingConfigurationSummary tracking = catalogLookupPort.requireTrackingConfiguration(companyId, variantId);
            if (tracking.batchTrackingEnabled()) {
                List<InventoryBatchEntity> batches = batchRepository.findAllByCompanyIdAndWarehouseIdAndProductVariantId(
                        companyId, command.warehouseId(), variantId);
                if (!batches.isEmpty()) {
                    for (InventoryBatchEntity batch : batches) {
                        items.add(stockCountItemRepository.save(new StockCountItemEntity(
                                companyId, header.getId(), variantId, batch.getId(), batch.getOnHandQuantity()
                        )));
                    }
                    continue;
                }
            }
            BigDecimal expected = balanceRepository
                    .findByCompanyIdAndWarehouseIdAndProductVariantId(companyId, command.warehouseId(), variantId)
                    .map(InventoryBalanceEntity::getOnHandQuantity)
                    .orElse(MoneyConstants.normalizeStorageAmount(BigDecimal.ZERO));
            items.add(stockCountItemRepository.save(new StockCountItemEntity(
                    companyId, header.getId(), variantId, null, expected
            )));
        }

        auditEventPublisher.record(AuditEventRequest.success(
                companyId,
                principal.principalId(),
                principal.actorType(),
                "STOCK_COUNT_CREATED",
                "StockCount",
                header.getId(),
                null,
                Map.of("countNumber", header.getCountNumber(), "warehouseId", header.getWarehouseId()),
                ipAddress
        ));
        return helper.toStockCountView(header, items);
    }

    @Transactional
    StockCountView completeStockCount(
            AuthenticatedPrincipal principal,
            UUID stockCountId,
            CompleteStockCountCommand command,
            String ipAddress
    ) {
        UUID companyId = helper.requireCompanyId(principal);
        CompanyView company = companyManagementPort.requireActiveCompany(companyId);
        tenantContextPort.applyTransactionTenantContext(companyId);

        StockCountEntity count = stockCountRepository.findByIdAndCompanyIdForUpdate(stockCountId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("StockCount", stockCountId));
        helper.enforceWarehouseAccess(principal, count.getWarehouseId());
        if (count.getStatus() != StockCountStatus.OPEN) {
            throw new BusinessRuleException("STOCK_COUNT_NOT_OPEN", "Stock count is already " + count.getStatus());
        }

        List<StockCountItemEntity> existingItems = stockCountItemRepository
                .findAllByCompanyIdAndStockCountIdOrderByCreatedAtAsc(companyId, stockCountId);
        Map<UUID, StockCountItemEntity> itemsById = new LinkedHashMap<>();
        for (StockCountItemEntity item : existingItems) {
            itemsById.put(item.getId(), item);
        }

        boolean applyAdjustments = Boolean.TRUE.equals(command.applyAdjustments());
        List<WarehouseVariantKey> lockKeys = existingItems.stream()
                .map(i -> new WarehouseVariantKey(count.getWarehouseId(), i.getProductVariantId()))
                .toList();
        Map<WarehouseVariantKey, InventoryBalanceEntity> lockedBalances =
                helper.lockBalancesInDeterministicOrder(companyId, lockKeys);

        Instant now = Instant.now();
        LocalDate today = helper.todayUtc();

        for (StockCountLineInput input : command.items()) {
            StockCountItemEntity item = itemsById.get(input.itemId());
            if (item == null) {
                throw new ResourceNotFoundException("StockCountItem", input.itemId());
            }
            BigDecimal counted = MoneyConstants.normalizeStorageAmount(input.countedQuantity());
            BigDecimal discrepancy = MoneyConstants.normalizeStorageAmount(counted.subtract(item.getExpectedQuantity()));
            UUID movementId = null;
            boolean adjusted = false;

            if (applyAdjustments && discrepancy.compareTo(BigDecimal.ZERO) != 0) {
                TrackingConfigurationSummary tracking = catalogLookupPort.requireTrackingConfiguration(
                        companyId, item.getProductVariantId());
                if (tracking.serialTrackingEnabled()) {
                    throw new BusinessRuleException(
                            "SERIAL_VARIANCE_REQUIRES_EXPLICIT_ADJUSTMENT",
                            "Serial-tracked count discrepancies require explicit serial adjustment via /inventory/adjustments"
                    );
                }

                InventoryBalanceEntity balance = lockedBalances.get(
                        new WarehouseVariantKey(count.getWarehouseId(), item.getProductVariantId()));
                BigDecimal beforeOnHand = balance.getOnHandQuantity();
                BigDecimal beforeReserved = balance.getReservedQuantity();

                if (discrepancy.compareTo(BigDecimal.ZERO) > 0) {
                    BigDecimal unitCost = resolvePositiveAdjustmentUnitCost(
                            companyId, count.getWarehouseId(), item.getProductVariantId(), input.unitCost()
                    );
                    BigDecimal totalCost = MoneyConstants.normalizeStorageAmount(discrepancy.multiply(unitCost));
                    balance.increaseOnHand(discrepancy);
                    balanceRepository.save(balance);
                    if (item.getBatchId() != null) {
                        InventoryBatchEntity batch = batchRepository.findByIdForUpdate(
                                item.getBatchId(), companyId, count.getWarehouseId(), item.getProductVariantId()
                        ).orElseThrow(() -> new ResourceNotFoundException("InventoryBatch", item.getBatchId()));
                        batch.increaseOnHand(discrepancy, today);
                        batchRepository.save(batch);
                    }
                    InventoryMovementEntity movement = helper.recordMovement(
                            companyId,
                            count.getWarehouseId(),
                            item.getProductVariantId(),
                            MovementType.COUNT_VARIANCE_IN,
                            discrepancy,
                            beforeOnHand,
                            balance.getOnHandQuantity(),
                            beforeReserved,
                            balance.getReservedQuantity(),
                            unitCost,
                            totalCost,
                            company.defaultCurrency(),
                            item.getBatchId(),
                            null,
                            null,
                            List.of(),
                            "STOCK_COUNT",
                            count.getId(),
                            count.getCountNumber(),
                            helper.trimToNull(input.varianceReason()),
                            principal.principalId(),
                            principal.actorType(),
                            now
                    );
                    movementId = movement.getId();
                    costingPort.createLayer(new CreateCostLayerCommand(
                            companyId,
                            count.getWarehouseId(),
                            item.getProductVariantId(),
                            item.getBatchId(),
                            "COUNT_VARIANCE_IN",
                            count.getId(),
                            count.getCountNumber(),
                            null,
                            null,
                            movementId,
                            unitCost,
                            company.defaultCurrency(),
                            discrepancy,
                            now,
                            now
                    ));
                } else {
                    BigDecimal shortage = discrepancy.abs();
                    boolean batchOrExpiry = tracking.batchTrackingEnabled() || tracking.expiryTrackingEnabled();
                    BigDecimal nonExpiredEligible = helper.computeNonExpiredEligible(
                            companyId, balance, batchOrExpiry, today);
                    balance.decreaseEligibleOnHand(shortage, nonExpiredEligible);
                    balanceRepository.save(balance);
                    if (item.getBatchId() != null) {
                        InventoryBatchEntity batch = batchRepository.findByIdForUpdate(
                                item.getBatchId(), companyId, count.getWarehouseId(), item.getProductVariantId()
                        ).orElseThrow(() -> new ResourceNotFoundException("InventoryBatch", item.getBatchId()));
                        batch.decreaseEligibleOnHand(shortage, today);
                        batchRepository.save(batch);
                    }
                    FifoConsumptionResult consumed = costingPort.consumeFifo(new ConsumeFifoCommand(
                            companyId,
                            count.getWarehouseId(),
                            item.getProductVariantId(),
                            item.getBatchId(),
                            null,
                            shortage,
                            "ADJUSTMENT_OUT",
                            null,
                            "STOCK_COUNT",
                            count.getId(),
                            now
                    ));
                    InventoryMovementEntity movement = helper.recordMovement(
                            companyId,
                            count.getWarehouseId(),
                            item.getProductVariantId(),
                            MovementType.COUNT_VARIANCE_OUT,
                            shortage,
                            beforeOnHand,
                            balance.getOnHandQuantity(),
                            beforeReserved,
                            balance.getReservedQuantity(),
                            consumed.weightedAverageUnitCost(),
                            consumed.totalCost(),
                            company.defaultCurrency(),
                            item.getBatchId(),
                            null,
                            null,
                            List.of(),
                            "STOCK_COUNT",
                            count.getId(),
                            count.getCountNumber(),
                            helper.trimToNull(input.varianceReason()),
                            principal.principalId(),
                            principal.actorType(),
                            now
                    );
                    movementId = movement.getId();
                }
                adjusted = true;
            }

            item.recordCount(counted, helper.trimToNull(input.varianceReason()), adjusted, movementId);
            stockCountItemRepository.save(item);
        }

        count.complete(principal.principalId(), now);
        stockCountRepository.save(count);

        outboxEventPublisher.publish(new OutboxEventRequest(
                companyId,
                "StockCount",
                count.getId(),
                "INVENTORY_STOCK_COUNT_COMPLETED",
                Map.of("stockCountId", count.getId(), "countNumber", count.getCountNumber())
        ));
        auditEventPublisher.record(AuditEventRequest.success(
                companyId,
                principal.principalId(),
                principal.actorType(),
                "STOCK_COUNT_COMPLETED",
                "StockCount",
                count.getId(),
                null,
                Map.of("countNumber", count.getCountNumber(), "applyAdjustments", applyAdjustments),
                ipAddress
        ));
        return helper.toStockCountView(count, existingItems);
    }

    private InventoryBatchEntity resolveBatchForAdjustment(
            UUID companyId,
            CreateAdjustmentCommand command,
            AdjustmentType type,
            String sourcePool,
            BigDecimal qty,
            LocalDate today
    ) {
        InventoryBatchEntity batch = null;
        if (command.batchId() != null) {
            batch = batchRepository.findByIdForUpdate(
                    command.batchId(), companyId, command.warehouseId(), command.productVariantId()
            ).orElseThrow(() -> new ResourceNotFoundException("InventoryBatch", command.batchId()));
        } else if (command.batchNumber() != null && !command.batchNumber().isBlank()) {
            String trimmedBatch = command.batchNumber().trim();
            batch = batchRepository.findByCompanyIdAndWarehouseIdAndProductVariantIdAndBatchNumberIgnoreCase(
                    companyId, command.warehouseId(), command.productVariantId(), trimmedBatch
            ).orElse(null);
            if (batch == null && type == AdjustmentType.INCREASE) {
                batch = new InventoryBatchEntity(
                        companyId,
                        command.warehouseId(),
                        command.productVariantId(),
                        trimmedBatch,
                        command.manufactureDate(),
                        command.expiryDate()
                );
            }
        }
        if (batch == null) {
            throw new BusinessRuleException(
                    "BATCH_REQUIRED_FOR_ADJUSTMENT",
                    "batchId or batchNumber is required for batch-tracked adjustment"
            );
        }

        switch (type) {
            case INCREASE -> batch.increaseOnHand(qty, today);
            case DECREASE -> {
                switch (sourcePool) {
                    case "DAMAGED" -> batch.decreaseDamaged(qty, today);
                    case "QUARANTINED" -> batch.decreaseQuarantined(qty, today);
                    default -> batch.decreaseEligibleOnHand(qty, today);
                }
            }
            case MARK_DAMAGED -> batch.markDamaged(qty, today);
            case MARK_QUARANTINED -> batch.markQuarantined(qty, today);
            case RESTORE_AVAILABLE -> {
                boolean fromDamaged = "DAMAGED".equals(sourcePool)
                        || ("AUTO".equals(sourcePool) && batch.getDamagedQuantity().compareTo(qty) >= 0);
                if (fromDamaged) {
                    batch.restoreFromDamaged(qty, today);
                } else {
                    batch.restoreFromQuarantined(qty, today);
                }
            }
        }
        return batchRepository.save(batch);
    }

    private void applySerialAdjustment(
            UUID companyId,
            UUID warehouseId,
            UUID variantId,
            UUID batchId,
            AdjustmentType type,
            String sourcePool,
            int count,
            List<String> requestedSerials,
            UUID createdLayerId
    ) {
        if (type == AdjustmentType.INCREASE) {
            if (serialRepository.existsByCompanyIdAndProductVariantIdAndSerialNumberIn(companyId, variantId, requestedSerials)) {
                throw new ConflictException("DUPLICATE_SERIAL_NUMBER", "One or more serial numbers already exist");
            }
            List<InventorySerialItemEntity> items = requestedSerials.stream()
                    .map(sn -> new InventorySerialItemEntity(companyId, warehouseId, variantId, batchId, sn, createdLayerId))
                    .toList();
            serialRepository.saveAll(items);
            return;
        }

        SerialItemStatus requiredCurrentStatus = switch (type) {
            case MARK_DAMAGED, MARK_QUARANTINED -> SerialItemStatus.AVAILABLE;
            case DECREASE -> switch (sourcePool) {
                case "DAMAGED" -> SerialItemStatus.DAMAGED;
                case "QUARANTINED" -> SerialItemStatus.QUARANTINED;
                default -> SerialItemStatus.AVAILABLE;
            };
            case RESTORE_AVAILABLE -> "QUARANTINED".equals(sourcePool)
                    ? SerialItemStatus.QUARANTINED
                    : SerialItemStatus.DAMAGED;
            default -> SerialItemStatus.AVAILABLE;
        };

        List<InventorySerialItemEntity> selected;
        if (!requestedSerials.isEmpty()) {
            selected = serialRepository.findBySerialNumbersForUpdate(companyId, variantId, requestedSerials);
            if (selected.size() != requestedSerials.size()) {
                throw new BusinessRuleException("SERIAL_NOT_FOUND", "One or more serial numbers were not found");
            }
            for (InventorySerialItemEntity s : selected) {
                if (!warehouseId.equals(s.getWarehouseId()) || s.getStatus() != requiredCurrentStatus) {
                    throw new BusinessRuleException(
                            "SERIAL_STATUS_MISMATCH",
                            "Serial " + s.getSerialNumber() + " is not in status " + requiredCurrentStatus
                    );
                }
            }
        } else {
            selected = serialRepository.findAllByCompanyIdAndWarehouseIdAndProductVariantIdAndStatus(
                    companyId, warehouseId, variantId, requiredCurrentStatus).stream()
                    .filter(s -> batchId == null || batchId.equals(s.getBatchId()))
                    .limit(count)
                    .toList();
            if (selected.size() < count) {
                throw new BusinessRuleException(
                        "INSUFFICIENT_SERIALS_IN_STATUS",
                        "Fewer than " + count + " serial items found in status " + requiredCurrentStatus
                );
            }
        }

        for (InventorySerialItemEntity s : selected) {
            switch (type) {
                case DECREASE -> s.markAdjustedOut();
                case MARK_DAMAGED -> s.markDamaged();
                case MARK_QUARANTINED -> s.markQuarantined();
                case RESTORE_AVAILABLE -> s.restoreAvailable();
                default -> { }
            }
        }
        serialRepository.saveAll(selected);
    }

    private BigDecimal resolvePositiveAdjustmentUnitCost(
            UUID companyId,
            UUID warehouseId,
            UUID variantId,
            BigDecimal providedUnitCost
    ) {
        if (providedUnitCost != null) {
            return MoneyConstants.normalizeStorageAmount(providedUnitCost);
        }
        return costingPort.findLatestUnitCost(companyId, warehouseId, variantId)
                .orElseThrow(() -> new BusinessRuleException(
                        "UNIT_COST_REQUIRED",
                        "unitCost is required when increasing stock with no prior FIFO cost layer"
                ));
    }

    private AdjustmentType parseAdjustmentType(String raw) {
        try {
            return AdjustmentType.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (Exception ex) {
            throw new BadRequestException("INVALID_ADJUSTMENT_TYPE", "Invalid adjustmentType: " + raw);
        }
    }

    private String normalizeSourcePool(String raw) {
        if (raw == null || raw.isBlank()) {
            return "AUTO";
        }
        String upper = raw.trim().toUpperCase(Locale.ROOT);
        if (!upper.equals("AVAILABLE") && !upper.equals("DAMAGED") && !upper.equals("QUARANTINED")) {
            throw new BadRequestException("INVALID_SOURCE_POOL", "sourcePool must be AVAILABLE, DAMAGED, or QUARANTINED");
        }
        return upper;
    }
}

