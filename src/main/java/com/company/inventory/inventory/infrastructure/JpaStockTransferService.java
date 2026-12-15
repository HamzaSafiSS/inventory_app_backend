package com.company.inventory.inventory.infrastructure;

import com.company.inventory.audit.application.AuditEventPublisher;
import com.company.inventory.audit.application.AuditEventRequest;
import com.company.inventory.background.application.OutboxEventPublisher;
import com.company.inventory.background.application.OutboxEventRequest;
import com.company.inventory.catalog.application.CatalogLookupPort;
import com.company.inventory.catalog.application.CatalogLookupPort.TrackingConfigurationSummary;
import com.company.inventory.common.api.PagedResponse;
import com.company.inventory.common.application.security.AuthenticatedPrincipal;
import com.company.inventory.common.domain.MoneyConstants;
import com.company.inventory.common.exception.BadRequestException;
import com.company.inventory.common.exception.BusinessRuleException;
import com.company.inventory.common.exception.ConflictException;
import com.company.inventory.common.exception.ForbiddenException;
import com.company.inventory.common.exception.ResourceNotFoundException;
import com.company.inventory.costing.application.CostingPort;
import com.company.inventory.costing.application.CostingPort.ConsumeFifoCommand;
import com.company.inventory.costing.application.CostingPort.ConsumedCostSlice;
import com.company.inventory.costing.application.CostingPort.CostLayerView;
import com.company.inventory.costing.application.CostingPort.CreateCostLayerCommand;
import com.company.inventory.costing.application.CostingPort.FifoConsumptionResult;
import com.company.inventory.costing.application.CostingPort.RecordTransferLossCommand;
import com.company.inventory.inventory.application.StockTransferService;
import com.company.inventory.inventory.domain.BatchStatus;
import com.company.inventory.inventory.domain.InventoryBalanceEntity;
import com.company.inventory.inventory.domain.InventoryBatchEntity;
import com.company.inventory.inventory.domain.InventorySerialItemEntity;
import com.company.inventory.inventory.domain.MovementType;
import com.company.inventory.inventory.domain.SerialItemStatus;
import com.company.inventory.inventory.domain.StockTransferCostSliceEntity;
import com.company.inventory.inventory.domain.StockTransferEntity;
import com.company.inventory.inventory.domain.StockTransferItemEntity;
import com.company.inventory.inventory.domain.TransferStatus;
import com.company.inventory.inventory.infrastructure.InventorySupportHelper.WarehouseVariantKey;
import com.company.inventory.organization.application.WarehouseLookupPort;
import com.company.inventory.tenant.application.CompanyManagementPort;
import com.company.inventory.tenant.application.CompanyView;
import com.company.inventory.tenant.application.TenantContextPort;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
class JpaStockTransferService implements StockTransferService {

    private final StockTransferRepository transferRepository;
    private final StockTransferItemRepository transferItemRepository;
    private final StockTransferCostSliceRepository sliceRepository;
    private final InventoryBalanceRepository balanceRepository;
    private final InventoryBatchRepository batchRepository;
    private final InventorySerialItemRepository serialRepository;
    private final InventorySupportHelper helper;
    private final CostingPort costingPort;
    private final CatalogLookupPort catalogLookupPort;
    private final WarehouseLookupPort warehouseLookupPort;
    private final CompanyManagementPort companyManagementPort;
    private final TenantContextPort tenantContextPort;
    private final OutboxEventPublisher outboxEventPublisher;
    private final AuditEventPublisher auditEventPublisher;

    JpaStockTransferService(
            StockTransferRepository transferRepository,
            StockTransferItemRepository transferItemRepository,
            StockTransferCostSliceRepository sliceRepository,
            InventoryBalanceRepository balanceRepository,
            InventoryBatchRepository batchRepository,
            InventorySerialItemRepository serialRepository,
            InventorySupportHelper helper,
            CostingPort costingPort,
            CatalogLookupPort catalogLookupPort,
            WarehouseLookupPort warehouseLookupPort,
            CompanyManagementPort companyManagementPort,
            TenantContextPort tenantContextPort,
            OutboxEventPublisher outboxEventPublisher,
            AuditEventPublisher auditEventPublisher
    ) {
        this.transferRepository = transferRepository;
        this.transferItemRepository = transferItemRepository;
        this.sliceRepository = sliceRepository;
        this.balanceRepository = balanceRepository;
        this.batchRepository = batchRepository;
        this.serialRepository = serialRepository;
        this.helper = helper;
        this.costingPort = costingPort;
        this.catalogLookupPort = catalogLookupPort;
        this.warehouseLookupPort = warehouseLookupPort;
        this.companyManagementPort = companyManagementPort;
        this.tenantContextPort = tenantContextPort;
        this.outboxEventPublisher = outboxEventPublisher;
        this.auditEventPublisher = auditEventPublisher;
    }

    @Override
    @Transactional(readOnly = true)
    public PagedResponse<StockTransferView> listTransfers(
            AuthenticatedPrincipal principal,
            UUID sourceWarehouseId,
            UUID destinationWarehouseId,
            String status,
            Pageable pageable
    ) {
        UUID companyId = helper.requireCompanyId(principal);
        tenantContextPort.applyTransactionTenantContext(companyId);
        helper.enforceWarehouseAccess(principal, sourceWarehouseId);
        helper.enforceWarehouseAccess(principal, destinationWarehouseId);
        if (!principal.companyWideLocationAccess() && principal.allowedWarehouseIds().isEmpty()) {
            return PagedResponse.from(Page.empty(pageable));
        }
        TransferStatus parsedStatus = parseStatus(status);

        Specification<StockTransferEntity> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("companyId"), companyId));
            if (sourceWarehouseId != null) {
                predicates.add(cb.equal(root.get("sourceWarehouseId"), sourceWarehouseId));
            }
            if (destinationWarehouseId != null) {
                predicates.add(cb.equal(root.get("destinationWarehouseId"), destinationWarehouseId));
            }
            if (sourceWarehouseId == null && destinationWarehouseId == null && !principal.companyWideLocationAccess()) {
                predicates.add(cb.or(
                        root.get("sourceWarehouseId").in(principal.allowedWarehouseIds()),
                        root.get("destinationWarehouseId").in(principal.allowedWarehouseIds())
                ));
            }
            if (parsedStatus != null) {
                predicates.add(cb.equal(root.get("status"), parsedStatus));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };

        boolean includeCost = principal.hasPermission("INVENTORY_COST_VIEW");
        return PagedResponse.from(transferRepository.findAll(spec, pageable).map(t -> toTransferView(companyId, t, includeCost)));
    }

    @Override
    @Transactional
    public StockTransferView createTransfer(
            AuthenticatedPrincipal principal,
            CreateTransferCommand command,
            String ipAddress
    ) {
        UUID companyId = helper.requireCompanyId(principal);
        companyManagementPort.requireActiveCompany(companyId);
        tenantContextPort.applyTransactionTenantContext(companyId);
        helper.enforceWarehouseAccess(principal, command.sourceWarehouseId());

        warehouseLookupPort.requireActiveWarehouse(companyId, command.sourceWarehouseId());
        warehouseLookupPort.requireActiveWarehouse(companyId, command.destinationWarehouseId());

        String transferNumber = command.transferNumber().trim();
        if (transferRepository.existsByCompanyIdAndTransferNumberIgnoreCase(companyId, transferNumber)) {
            throw new ConflictException(
                    "DUPLICATE_TRANSFER_NUMBER",
                    "Transfer number already exists in this company: " + transferNumber
            );
        }

        StockTransferEntity transfer = transferRepository.saveAndFlush(new StockTransferEntity(
                companyId,
                transferNumber,
                command.sourceWarehouseId(),
                command.destinationWarehouseId(),
                helper.trimToNull(command.notes()),
                principal.principalId()
        ));

        for (CreateTransferItemInput input : command.items()) {
            catalogLookupPort.requireActiveVariant(companyId, input.productVariantId());
            TrackingConfigurationSummary tracking = catalogLookupPort.requireTrackingConfiguration(
                    companyId, input.productVariantId());
            BigDecimal qty = MoneyConstants.normalizeStorageAmount(input.quantity());
            List<String> serials = helper.normalizeAndValidateSerials(tracking, qty, input.serialNumbers(), false);

            InventoryBatchEntity sourceBatch = null;
            if (input.sourceBatchId() != null) {
                sourceBatch = batchRepository.findByIdAndCompanyId(input.sourceBatchId(), companyId)
                        .orElse(null);
                if (sourceBatch == null
                        || !sourceBatch.getWarehouseId().equals(command.sourceWarehouseId())
                        || !sourceBatch.getProductVariantId().equals(input.productVariantId())) {
                    throw new ResourceNotFoundException("InventoryBatch", input.sourceBatchId());
                }
            }

            transferItemRepository.save(new StockTransferItemEntity(
                    companyId,
                    transfer.getId(),
                    input.productVariantId(),
                    sourceBatch != null ? sourceBatch.getId() : null,
                    sourceBatch != null ? sourceBatch.getBatchNumber() : null,
                    sourceBatch != null ? sourceBatch.getManufactureDate() : null,
                    sourceBatch != null ? sourceBatch.getExpiryDate() : null,
                    qty,
                    helper.serializeSerials(serials)
            ));
        }

        auditEventPublisher.record(AuditEventRequest.success(
                companyId,
                principal.principalId(),
                principal.actorType(),
                "STOCK_TRANSFER_CREATED",
                "StockTransfer",
                transfer.getId(),
                null,
                Map.of(
                        "transferNumber", transfer.getTransferNumber(),
                        "sourceWarehouseId", transfer.getSourceWarehouseId(),
                        "destinationWarehouseId", transfer.getDestinationWarehouseId()
                ),
                ipAddress
        ));
        return toTransferView(companyId, transfer, principal.hasPermission("INVENTORY_COST_VIEW"));
    }

    @Override
    @Transactional(readOnly = true)
    public StockTransferView getTransfer(AuthenticatedPrincipal principal, UUID transferId) {
        UUID companyId = helper.requireCompanyId(principal);
        tenantContextPort.applyTransactionTenantContext(companyId);
        StockTransferEntity transfer = transferRepository.findByIdAndCompanyId(transferId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("StockTransfer", transferId));
        if (!principal.companyWideLocationAccess()
                && !principal.allowedWarehouseIds().contains(transfer.getSourceWarehouseId())
                && !principal.allowedWarehouseIds().contains(transfer.getDestinationWarehouseId())) {
            throw new ForbiddenException("LOCATION_ACCESS_DENIED", "You do not have access to this transfer");
        }
        return toTransferView(companyId, transfer, principal.hasPermission("INVENTORY_COST_VIEW"));
    }

    @Override
    @Transactional
    public StockTransferView dispatchTransfer(
            AuthenticatedPrincipal principal,
            UUID transferId,
            String ipAddress
    ) {
        UUID companyId = helper.requireCompanyId(principal);
        CompanyView company = companyManagementPort.requireActiveCompany(companyId);
        tenantContextPort.applyTransactionTenantContext(companyId);

        StockTransferEntity transfer = transferRepository.findByIdAndCompanyIdForUpdate(transferId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("StockTransfer", transferId));
        helper.enforceWarehouseAccess(principal, transfer.getSourceWarehouseId());
        warehouseLookupPort.requireActiveWarehouse(companyId, transfer.getSourceWarehouseId());
        warehouseLookupPort.requireActiveWarehouse(companyId, transfer.getDestinationWarehouseId());

        if (transfer.getStatus() != TransferStatus.DRAFT) {
            throw new BusinessRuleException("TRANSFER_NOT_DRAFT", "Only DRAFT transfers can be dispatched");
        }

        List<StockTransferItemEntity> items = transferItemRepository
                .findAllByCompanyIdAndTransferIdOrderByCreatedAtAsc(companyId, transferId);

        List<WarehouseVariantKey> lockKeys = new ArrayList<>();
        for (StockTransferItemEntity item : items) {
            lockKeys.add(new WarehouseVariantKey(transfer.getSourceWarehouseId(), item.getProductVariantId()));
            lockKeys.add(new WarehouseVariantKey(transfer.getDestinationWarehouseId(), item.getProductVariantId()));
        }
        Map<WarehouseVariantKey, InventoryBalanceEntity> lockedBalances =
                helper.lockBalancesInDeterministicOrder(companyId, lockKeys);

        Instant now = Instant.now();
        LocalDate today = helper.todayUtc();

        for (StockTransferItemEntity item : items) {
            TrackingConfigurationSummary tracking = catalogLookupPort.requireTrackingConfiguration(
                    companyId, item.getProductVariantId());
            BigDecimal qty = item.getRequestedQuantity();

            InventoryBalanceEntity srcBalance = lockedBalances.get(
                    new WarehouseVariantKey(transfer.getSourceWarehouseId(), item.getProductVariantId()));
            InventoryBalanceEntity dstBalance = lockedBalances.get(
                    new WarehouseVariantKey(transfer.getDestinationWarehouseId(), item.getProductVariantId()));

            BigDecimal srcBeforeOnHand = srcBalance.getOnHandQuantity();
            BigDecimal srcBeforeReserved = srcBalance.getReservedQuantity();
            boolean batchOrExpiry = tracking.batchTrackingEnabled() || tracking.expiryTrackingEnabled();
            BigDecimal nonExpiredEligible = helper.computeNonExpiredEligible(
                    companyId, srcBalance, batchOrExpiry, today);

            srcBalance.decreaseEligibleOnHand(qty, nonExpiredEligible);
            dstBalance.addInTransit(qty);
            balanceRepository.save(srcBalance);
            balanceRepository.save(dstBalance);

            UUID resolvedSourceBatchId = item.getSourceBatchId();
            String resolvedBatchNumber = item.getBatchNumber();
            LocalDate resolvedMfgDate = item.getManufactureDate();
            LocalDate resolvedExpDate = item.getExpiryDate();

            if (tracking.batchTrackingEnabled()) {
                InventoryBatchEntity sourceBatch = resolveAndConsumeSourceBatchForTransfer(
                        companyId, transfer.getSourceWarehouseId(), item, qty, today
                );
                resolvedSourceBatchId = sourceBatch.getId();
                resolvedBatchNumber = sourceBatch.getBatchNumber();
                resolvedMfgDate = sourceBatch.getManufactureDate();
                resolvedExpDate = sourceBatch.getExpiryDate();
            }

            List<String> serials = helper.deserializeSerials(item.getSerialNumbersJson());
            UUID preferredLayerId = null;
            if (tracking.serialTrackingEnabled()) {
                List<InventorySerialItemEntity> movedSerials = lockAndMarkSerialsInTransit(
                        companyId,
                        transfer.getSourceWarehouseId(),
                        item.getProductVariantId(),
                        resolvedSourceBatchId,
                        qty.intValueExact(),
                        serials,
                        transfer.getId(),
                        today
                );
                serials = movedSerials.stream().map(InventorySerialItemEntity::getSerialNumber).toList();
                if (movedSerials.size() == 1) {
                    preferredLayerId = movedSerials.getFirst().getCostLayerId();
                }
            }

            FifoConsumptionResult fifo = costingPort.consumeFifo(new ConsumeFifoCommand(
                    companyId,
                    transfer.getSourceWarehouseId(),
                    item.getProductVariantId(),
                    resolvedSourceBatchId,
                    preferredLayerId,
                    qty,
                    "TRANSFER_OUT",
                    null,
                    "STOCK_TRANSFER",
                    transfer.getId(),
                    now
            ));

            int seq = 1;
            for (ConsumedCostSlice slice : fifo.slices()) {
                sliceRepository.save(new StockTransferCostSliceEntity(
                        companyId,
                        item.getId(),
                        slice.costLayerId(),
                        slice.originCostLayerId(),
                        slice.unitCost(),
                        slice.currency(),
                        slice.quantity(),
                        slice.acquiredAt(),
                        seq++
                ));
            }

            item.markDispatched(
                    resolvedSourceBatchId,
                    resolvedBatchNumber,
                    resolvedMfgDate,
                    resolvedExpDate,
                    qty,
                    helper.serializeSerials(serials)
            );
            transferItemRepository.save(item);

            helper.recordMovement(
                    companyId,
                    transfer.getSourceWarehouseId(),
                    item.getProductVariantId(),
                    MovementType.TRANSFER_OUT,
                    qty,
                    srcBeforeOnHand,
                    srcBalance.getOnHandQuantity(),
                    srcBeforeReserved,
                    srcBalance.getReservedQuantity(),
                    fifo.weightedAverageUnitCost(),
                    fifo.totalCost(),
                    company.defaultCurrency(),
                    resolvedSourceBatchId,
                    resolvedBatchNumber,
                    resolvedExpDate,
                    serials,
                    "STOCK_TRANSFER",
                    transfer.getId(),
                    transfer.getTransferNumber(),
                    "Transfer dispatched to warehouse " + transfer.getDestinationWarehouseId(),
                    principal.principalId(),
                    principal.actorType(),
                    now
            );
        }

        transfer.markDispatched(principal.principalId(), now);
        transferRepository.save(transfer);

        outboxEventPublisher.publish(new OutboxEventRequest(
                companyId,
                "StockTransfer",
                transfer.getId(),
                "INVENTORY_TRANSFER_DISPATCHED",
                Map.of("transferId", transfer.getId(), "transferNumber", transfer.getTransferNumber())
        ));
        auditEventPublisher.record(AuditEventRequest.success(
                companyId,
                principal.principalId(),
                principal.actorType(),
                "STOCK_TRANSFER_DISPATCHED",
                "StockTransfer",
                transfer.getId(),
                null,
                Map.of("transferNumber", transfer.getTransferNumber(), "status", transfer.getStatus().name()),
                ipAddress
        ));
        return toTransferView(companyId, transfer, principal.hasPermission("INVENTORY_COST_VIEW"));
    }

    @Override
    @Transactional
    public StockTransferView receiveTransfer(
            AuthenticatedPrincipal principal,
            UUID transferId,
            ReceiveTransferCommand command,
            String ipAddress
    ) {
        UUID companyId = helper.requireCompanyId(principal);
        CompanyView company = companyManagementPort.requireActiveCompany(companyId);
        tenantContextPort.applyTransactionTenantContext(companyId);

        StockTransferEntity transfer = transferRepository.findByIdAndCompanyIdForUpdate(transferId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("StockTransfer", transferId));
        helper.enforceWarehouseAccess(principal, transfer.getDestinationWarehouseId());
        warehouseLookupPort.requireActiveWarehouse(companyId, transfer.getDestinationWarehouseId());

        if (transfer.getStatus() != TransferStatus.IN_TRANSIT
                && transfer.getStatus() != TransferStatus.PARTIALLY_RECEIVED) {
            throw new BusinessRuleException(
                    "TRANSFER_NOT_RECEIVABLE",
                    "Only IN_TRANSIT or PARTIALLY_RECEIVED transfers can be received"
            );
        }

        List<StockTransferItemEntity> transferItems = transferItemRepository
                .findAllByCompanyIdAndTransferIdOrderByCreatedAtAsc(companyId, transferId);
        Map<UUID, StockTransferItemEntity> itemMap = new LinkedHashMap<>();
        List<WarehouseVariantKey> lockKeys = new ArrayList<>();
        for (StockTransferItemEntity item : transferItems) {
            itemMap.put(item.getId(), item);
            lockKeys.add(new WarehouseVariantKey(transfer.getDestinationWarehouseId(), item.getProductVariantId()));
        }
        Map<WarehouseVariantKey, InventoryBalanceEntity> lockedBalances =
                helper.lockBalancesInDeterministicOrder(companyId, lockKeys);

        Instant now = Instant.now();
        LocalDate today = helper.todayUtc();

        for (ReceiveTransferItemInput input : command.items()) {
            StockTransferItemEntity item = itemMap.get(input.transferItemId());
            if (item == null) {
                throw new ResourceNotFoundException("StockTransferItem", input.transferItemId());
            }
            TrackingConfigurationSummary tracking = catalogLookupPort.requireTrackingConfiguration(
                    companyId, item.getProductVariantId());

            BigDecimal goodQty = MoneyConstants.normalizeStorageAmount(input.receivedQuantity());
            BigDecimal damagedQty = MoneyConstants.normalizeStorageAmount(
                    input.damagedQuantity() != null ? input.damagedQuantity() : BigDecimal.ZERO);
            BigDecimal lostQty = MoneyConstants.normalizeStorageAmount(
                    input.lostQuantity() != null ? input.lostQuantity() : BigDecimal.ZERO);
            BigDecimal totalSettled = MoneyConstants.normalizeStorageAmount(goodQty.add(damagedQty).add(lostQty));
            if (totalSettled.compareTo(BigDecimal.ZERO) <= 0) {
                throw new BusinessRuleException(
                        "INVALID_RECEIPT_QUANTITY",
                        "Total received, damaged, and lost quantity must be positive"
                );
            }

            InventoryBalanceEntity dstBalance = lockedBalances.get(
                    new WarehouseVariantKey(transfer.getDestinationWarehouseId(), item.getProductVariantId()));
            BigDecimal beforeOnHand = dstBalance.getOnHandQuantity();
            BigDecimal beforeReserved = dstBalance.getReservedQuantity();

            dstBalance.receiveFromInTransit(goodQty, damagedQty, lostQty);
            balanceRepository.save(dstBalance);

            item.applyReceipt(goodQty, damagedQty, lostQty, input.discrepancyNotes());
            transferItemRepository.save(item);

            InventoryBatchEntity dstBatch = null;
            if (tracking.batchTrackingEnabled() && item.getBatchNumber() != null) {
                dstBatch = resolveOrCreateDestinationBatch(
                        companyId, transfer.getDestinationWarehouseId(), item, goodQty, damagedQty, today
                );
            }

            List<StockTransferCostSliceEntity> slices = sliceRepository
                    .findAllByCompanyIdAndTransferItemIdOrderBySequenceOrderAsc(companyId, item.getId());

            BigDecimal receivedToStock = MoneyConstants.normalizeStorageAmount(goodQty.add(damagedQty));
            List<CostLayerView> createdLayers = new ArrayList<>();
            BigDecimal receivedCostTotal = BigDecimal.ZERO;

            if (receivedToStock.compareTo(BigDecimal.ZERO) > 0) {
                BigDecimal remainingToLayer = receivedToStock;
                for (StockTransferCostSliceEntity slice : slices) {
                    if (remainingToLayer.compareTo(BigDecimal.ZERO) <= 0) {
                        break;
                    }
                    BigDecimal taken = slice.consumeForReceipt(remainingToLayer);
                    if (taken.compareTo(BigDecimal.ZERO) <= 0) {
                        continue;
                    }
                    sliceRepository.save(slice);
                    CostLayerView created = costingPort.createLayer(new CreateCostLayerCommand(
                            companyId,
                            transfer.getDestinationWarehouseId(),
                            item.getProductVariantId(),
                            dstBatch != null ? dstBatch.getId() : null,
                            "TRANSFER_IN",
                            transfer.getId(),
                            transfer.getTransferNumber(),
                            slice.getOriginCostLayerId(),
                            slice.getSourceCostLayerId(),
                            null,
                            slice.getUnitCost(),
                            slice.getCurrency(),
                            taken,
                            slice.getAcquiredAt(),
                            now
                    ));
                    createdLayers.add(created);
                    receivedCostTotal = MoneyConstants.normalizeStorageAmount(
                            receivedCostTotal.add(taken.multiply(slice.getUnitCost())));
                    remainingToLayer = MoneyConstants.normalizeStorageAmount(remainingToLayer.subtract(taken));
                }

                BigDecimal avgUnitCost = receivedCostTotal.divide(
                        receivedToStock, MoneyConstants.DATABASE_SCALE, RoundingMode.HALF_UP);
                helper.recordMovement(
                        companyId,
                        transfer.getDestinationWarehouseId(),
                        item.getProductVariantId(),
                        MovementType.TRANSFER_IN,
                        receivedToStock,
                        beforeOnHand,
                        dstBalance.getOnHandQuantity(),
                        beforeReserved,
                        dstBalance.getReservedQuantity(),
                        avgUnitCost,
                        receivedCostTotal,
                        company.defaultCurrency(),
                        dstBatch != null ? dstBatch.getId() : null,
                        item.getBatchNumber(),
                        item.getExpiryDate(),
                        List.of(),
                        "STOCK_TRANSFER",
                        transfer.getId(),
                        transfer.getTransferNumber(),
                        damagedQty.compareTo(BigDecimal.ZERO) > 0
                                ? "Transfer received (good: " + goodQty + ", damaged: " + damagedQty + ")"
                                : "Transfer received from warehouse " + transfer.getSourceWarehouseId(),
                        principal.principalId(),
                        principal.actorType(),
                        now
                );
            }

            if (lostQty.compareTo(BigDecimal.ZERO) > 0) {
                BigDecimal remainingLost = lostQty;
                BigDecimal lostCostTotal = BigDecimal.ZERO;
                for (StockTransferCostSliceEntity slice : slices) {
                    if (remainingLost.compareTo(BigDecimal.ZERO) <= 0) {
                        break;
                    }
                    BigDecimal taken = slice.consumeForReceipt(remainingLost);
                    if (taken.compareTo(BigDecimal.ZERO) <= 0) {
                        continue;
                    }
                    sliceRepository.save(slice);
                    lostCostTotal = MoneyConstants.normalizeStorageAmount(
                            lostCostTotal.add(taken.multiply(slice.getUnitCost())));
                    costingPort.recordTransferLoss(new RecordTransferLossCommand(
                            companyId,
                            transfer.getDestinationWarehouseId(),
                            item.getProductVariantId(),
                            slice.getSourceCostLayerId(),
                            null,
                            taken,
                            slice.getUnitCost(),
                            slice.getCurrency(),
                            transfer.getId(),
                            now
                    ));
                    remainingLost = MoneyConstants.normalizeStorageAmount(remainingLost.subtract(taken));
                }
                BigDecimal avgLostUnitCost = lostCostTotal.divide(
                        lostQty, MoneyConstants.DATABASE_SCALE, RoundingMode.HALF_UP);
                helper.recordMovement(
                        companyId,
                        transfer.getDestinationWarehouseId(),
                        item.getProductVariantId(),
                        MovementType.TRANSFER_LOSS,
                        lostQty,
                        dstBalance.getOnHandQuantity(),
                        dstBalance.getOnHandQuantity(),
                        dstBalance.getReservedQuantity(),
                        dstBalance.getReservedQuantity(),
                        avgLostUnitCost,
                        lostCostTotal,
                        company.defaultCurrency(),
                        dstBatch != null ? dstBatch.getId() : null,
                        item.getBatchNumber(),
                        item.getExpiryDate(),
                        List.of(),
                        "STOCK_TRANSFER",
                        transfer.getId(),
                        transfer.getTransferNumber(),
                        helper.trimToNull(input.discrepancyNotes()) != null
                                ? input.discrepancyNotes().trim()
                                : "Stock lost in transit",
                        principal.principalId(),
                        principal.actorType(),
                        now
                );
            }

            if (tracking.serialTrackingEnabled()) {
                receiveInTransitSerials(
                        companyId,
                        transfer.getId(),
                        transfer.getDestinationWarehouseId(),
                        item.getProductVariantId(),
                        dstBatch != null ? dstBatch.getId() : null,
                        createdLayers.isEmpty() ? null : createdLayers.getFirst().id(),
                        goodQty,
                        damagedQty,
                        lostQty,
                        input
                );
            }
        }

        boolean fullySettled = transferItems.stream()
                .allMatch(i -> i.remainingInTransitQuantity().compareTo(BigDecimal.ZERO) == 0);
        boolean hasDiscrepancy = transferItems.stream().anyMatch(StockTransferItemEntity::hasDiscrepancy);
        transfer.updateReceiptProgress(fullySettled, hasDiscrepancy, principal.principalId(), now);
        transferRepository.save(transfer);

        outboxEventPublisher.publish(new OutboxEventRequest(
                companyId,
                "StockTransfer",
                transfer.getId(),
                "INVENTORY_TRANSFER_RECEIVED",
                Map.of("transferId", transfer.getId(), "status", transfer.getStatus().name())
        ));
        auditEventPublisher.record(AuditEventRequest.success(
                companyId,
                principal.principalId(),
                principal.actorType(),
                "STOCK_TRANSFER_RECEIVED",
                "StockTransfer",
                transfer.getId(),
                null,
                Map.of("transferNumber", transfer.getTransferNumber(), "status", transfer.getStatus().name()),
                ipAddress
        ));
        return toTransferView(companyId, transfer, principal.hasPermission("INVENTORY_COST_VIEW"));
    }

    private InventoryBatchEntity resolveAndConsumeSourceBatchForTransfer(
            UUID companyId,
            UUID sourceWarehouseId,
            StockTransferItemEntity item,
            BigDecimal qty,
            LocalDate today
    ) {
        InventoryBatchEntity batch;
        if (item.getSourceBatchId() != null) {
            batch = batchRepository.findByIdForUpdate(
                    item.getSourceBatchId(), companyId, sourceWarehouseId, item.getProductVariantId()
            ).orElseThrow(() -> new ResourceNotFoundException("InventoryBatch", item.getSourceBatchId()));
        } else {
            batch = batchRepository.findAllForUpdateOrderedByExpiry(companyId, sourceWarehouseId, item.getProductVariantId())
                    .stream()
                    .filter(b -> b.availableQuantity(today).compareTo(qty) >= 0)
                    .findFirst()
                    .orElseThrow(() -> new BusinessRuleException(
                            "BATCH_REQUIRED_FOR_TRANSFER",
                            "Specify sourceBatchId when transferring across multiple batches or insufficient single-batch stock"
                    ));
        }
        batch.decreaseEligibleOnHand(qty, today);
        return batchRepository.save(batch);
    }

    private InventoryBatchEntity resolveOrCreateDestinationBatch(
            UUID companyId,
            UUID destinationWarehouseId,
            StockTransferItemEntity item,
            BigDecimal goodQty,
            BigDecimal damagedQty,
            LocalDate today
    ) {
        InventoryBatchEntity batch = batchRepository
                .findByCompanyIdAndWarehouseIdAndProductVariantIdAndBatchNumberIgnoreCase(
                        companyId, destinationWarehouseId, item.getProductVariantId(), item.getBatchNumber())
                .orElseGet(() -> new InventoryBatchEntity(
                        companyId,
                        destinationWarehouseId,
                        item.getProductVariantId(),
                        item.getBatchNumber(),
                        item.getManufactureDate(),
                        item.getExpiryDate()
                ));
        if (goodQty.compareTo(BigDecimal.ZERO) > 0) {
            batch.increaseOnHand(goodQty, today);
        }
        if (damagedQty.compareTo(BigDecimal.ZERO) > 0) {
            batch.addDamagedOnReceipt(damagedQty, today);
        }
        return batchRepository.save(batch);
    }

    private List<InventorySerialItemEntity> lockAndMarkSerialsInTransit(
            UUID companyId,
            UUID sourceWarehouseId,
            UUID variantId,
            UUID sourceBatchId,
            int count,
            List<String> requestedSerials,
            UUID transferId,
            LocalDate today
    ) {
        List<InventorySerialItemEntity> selected;
        if (!requestedSerials.isEmpty()) {
            selected = serialRepository.findBySerialNumbersForUpdate(companyId, variantId, requestedSerials);
            if (selected.size() != requestedSerials.size()) {
                throw new BusinessRuleException("SERIAL_NOT_FOUND", "One or more requested serials were not found");
            }
            for (InventorySerialItemEntity s : selected) {
                if (!sourceWarehouseId.equals(s.getWarehouseId()) || s.getStatus() != SerialItemStatus.AVAILABLE) {
                    throw new BusinessRuleException(
                            "SERIAL_NOT_AVAILABLE",
                            "Serial " + s.getSerialNumber() + " is not available for transfer"
                    );
                }
                if (sourceBatchId != null && !sourceBatchId.equals(s.getBatchId())) {
                    throw new BusinessRuleException("SERIAL_BATCH_MISMATCH", "Serial batch mismatch");
                }
            }
        } else {
            List<InventorySerialItemEntity> candidates = serialRepository
                    .findAllByCompanyIdAndWarehouseIdAndProductVariantIdAndStatus(
                            companyId, sourceWarehouseId, variantId, SerialItemStatus.AVAILABLE);
            List<InventorySerialItemEntity> filtered = new ArrayList<>();
            for (InventorySerialItemEntity s : candidates) {
                if (sourceBatchId != null && !sourceBatchId.equals(s.getBatchId())) {
                    continue;
                }
                if (s.getBatchId() != null) {
                    InventoryBatchEntity b = batchRepository.findById(s.getBatchId()).orElse(null);
                    if (b != null && (b.getStatus() != BatchStatus.ACTIVE || b.isExpired(today))) {
                        continue;
                    }
                }
                filtered.add(s);
                if (filtered.size() == count) {
                    break;
                }
            }
            if (filtered.size() < count) {
                throw new BusinessRuleException("INSUFFICIENT_AVAILABLE_SERIALS", "Insufficient eligible serials for transfer");
            }
            selected = filtered;
        }
        for (InventorySerialItemEntity s : selected) {
            s.markInTransit(transferId);
        }
        return serialRepository.saveAll(selected);
    }

    private void receiveInTransitSerials(
            UUID companyId,
            UUID transferId,
            UUID destinationWarehouseId,
            UUID variantId,
            UUID destinationBatchId,
            UUID newCostLayerId,
            BigDecimal goodQty,
            BigDecimal damagedQty,
            BigDecimal lostQty,
            ReceiveTransferItemInput input
    ) {
        helper.validateWholeQuantityForSerial(goodQty);
        helper.validateWholeQuantityForSerial(damagedQty);
        helper.validateWholeQuantityForSerial(lostQty);

        int goodCount = goodQty.intValueExact();
        int dmgCount = damagedQty.intValueExact();
        int lostCount = lostQty.intValueExact();

        List<InventorySerialItemEntity> inTransit = serialRepository
                .findByTransferIdAndVariantForUpdate(companyId, transferId, variantId);
        Map<String, InventorySerialItemEntity> bySerial = new LinkedHashMap<>();
        for (InventorySerialItemEntity s : inTransit) {
            if (s.getStatus() == SerialItemStatus.IN_TRANSIT) {
                bySerial.put(s.getSerialNumber(), s);
            }
        }

        List<String> goodSerials = cleanSerialList(input.receivedSerialNumbers());
        List<String> dmgSerials = cleanSerialList(input.damagedSerialNumbers());
        List<String> lostSerials = cleanSerialList(input.lostSerialNumbers());

        boolean explicitSerialsProvided = !goodSerials.isEmpty() || !dmgSerials.isEmpty() || !lostSerials.isEmpty();
        if (explicitSerialsProvided) {
            if (goodSerials.size() != goodCount || dmgSerials.size() != dmgCount || lostSerials.size() != lostCount) {
                throw new BusinessRuleException(
                        "SERIAL_COUNT_MISMATCH",
                        "Serial counts must match received, damaged, and lost quantities"
                );
            }
            Set<String> seen = new LinkedHashSet<>();
            applySerialStatusList(goodSerials, bySerial, seen, destinationWarehouseId, destinationBatchId, newCostLayerId, SerialItemStatus.AVAILABLE, false);
            applySerialStatusList(dmgSerials, bySerial, seen, destinationWarehouseId, destinationBatchId, newCostLayerId, SerialItemStatus.DAMAGED, false);
            applySerialStatusList(lostSerials, bySerial, seen, destinationWarehouseId, destinationBatchId, newCostLayerId, SerialItemStatus.ADJUSTED_OUT, true);
        } else {
            int totalNeeded = goodCount + dmgCount + lostCount;
            if (bySerial.size() < totalNeeded) {
                throw new BusinessRuleException("INSUFFICIENT_IN_TRANSIT_SERIALS", "Insufficient in-transit serial items");
            }
            List<InventorySerialItemEntity> pool = new ArrayList<>(bySerial.values());
            int idx = 0;
            for (int i = 0; i < goodCount; i++) {
                pool.get(idx++).receiveAtDestination(destinationWarehouseId, destinationBatchId, newCostLayerId, SerialItemStatus.AVAILABLE);
            }
            for (int i = 0; i < dmgCount; i++) {
                pool.get(idx++).receiveAtDestination(destinationWarehouseId, destinationBatchId, newCostLayerId, SerialItemStatus.DAMAGED);
            }
            for (int i = 0; i < lostCount; i++) {
                pool.get(idx++).markLostInTransfer();
            }
        }
        serialRepository.saveAll(inTransit);
    }

    private void applySerialStatusList(
            List<String> serials,
            Map<String, InventorySerialItemEntity> bySerial,
            Set<String> seen,
            UUID destinationWarehouseId,
            UUID destinationBatchId,
            UUID newCostLayerId,
            SerialItemStatus targetStatus,
            boolean markLost
    ) {
        for (String sn : serials) {
            if (!seen.add(sn)) {
                throw new BusinessRuleException("DUPLICATE_SERIAL_NUMBER", "Duplicate serial in receipt: " + sn);
            }
            InventorySerialItemEntity entity = bySerial.get(sn);
            if (entity == null) {
                throw new BusinessRuleException("SERIAL_NOT_IN_TRANSIT", "Serial is not in transit on this transfer: " + sn);
            }
            if (markLost) {
                entity.markLostInTransfer();
            } else {
                entity.receiveAtDestination(destinationWarehouseId, destinationBatchId, newCostLayerId, targetStatus);
            }
        }
    }

    private List<String> cleanSerialList(List<String> raw) {
        if (raw == null) {
            return List.of();
        }
        return raw.stream().filter(s -> s != null && !s.isBlank()).map(String::trim).toList();
    }

    private TransferStatus parseStatus(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return TransferStatus.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException("INVALID_TRANSFER_STATUS", "Invalid transfer status: " + raw);
        }
    }

    private StockTransferView toTransferView(UUID companyId, StockTransferEntity transfer) {
        return toTransferView(companyId, transfer, true);
    }

    private StockTransferView toTransferView(UUID companyId, StockTransferEntity transfer, boolean includeCost) {
        List<StockTransferItemEntity> items = transferItemRepository
                .findAllByCompanyIdAndTransferIdOrderByCreatedAtAsc(companyId, transfer.getId());
        List<StockTransferItemView> itemViews = items.stream().map(item -> {
            List<StockTransferCostSliceView> slices = includeCost
                    ? sliceRepository
                            .findAllByCompanyIdAndTransferItemIdOrderBySequenceOrderAsc(companyId, item.getId())
                            .stream()
                            .map(s -> new StockTransferCostSliceView(
                                    s.getId(),
                                    s.getSourceCostLayerId(),
                                    s.getOriginCostLayerId(),
                                    s.getUnitCost(),
                                    s.getCurrency(),
                                    s.getDispatchedQuantity(),
                                    s.getRemainingInTransitQuantity(),
                                    s.getAcquiredAt(),
                                    s.getSequenceOrder()
                            ))
                            .toList()
                    : List.of();
            return new StockTransferItemView(
                    item.getId(),
                    item.getProductVariantId(),
                    item.getSourceBatchId(),
                    item.getBatchNumber(),
                    item.getManufactureDate(),
                    item.getExpiryDate(),
                    item.getRequestedQuantity(),
                    item.getDispatchedQuantity(),
                    item.getReceivedQuantity(),
                    item.getDamagedQuantity(),
                    item.getLostQuantity(),
                    item.remainingInTransitQuantity(),
                    item.getDiscrepancyNotes(),
                    helper.deserializeSerials(item.getSerialNumbersJson()),
                    slices
            );
        }).toList();

        return new StockTransferView(
                transfer.getId(),
                transfer.getCompanyId(),
                transfer.getTransferNumber(),
                transfer.getSourceWarehouseId(),
                transfer.getDestinationWarehouseId(),
                transfer.getStatus().name(),
                transfer.getNotes(),
                transfer.getCreatedByUserId(),
                transfer.getDispatchedByUserId(),
                transfer.getDispatchedAt(),
                transfer.getReceivedByUserId(),
                transfer.getCompletedAt(),
                itemViews,
                transfer.getCreatedAt()
        );
    }
}
