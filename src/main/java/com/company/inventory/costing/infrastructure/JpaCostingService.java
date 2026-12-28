package com.company.inventory.costing.infrastructure;

import com.company.inventory.common.api.PagedResponse;
import com.company.inventory.common.application.security.AuthenticatedPrincipal;
import com.company.inventory.common.domain.MoneyConstants;
import com.company.inventory.common.exception.BadRequestException;
import com.company.inventory.common.exception.BusinessRuleException;
import com.company.inventory.common.exception.ForbiddenException;
import com.company.inventory.costing.application.CostingPort;
import com.company.inventory.costing.domain.CostLayerSourceType;
import com.company.inventory.costing.domain.CostLayerStatus;
import com.company.inventory.costing.domain.CostTransactionEntity;
import com.company.inventory.costing.domain.CostTransactionType;
import com.company.inventory.costing.domain.FifoCostLayerEntity;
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
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Service
class JpaCostingService implements CostingPort {

    private final FifoCostLayerRepository layerRepository;
    private final CostTransactionRepository transactionRepository;
    private final TenantContextPort tenantContextPort;

    JpaCostingService(
            FifoCostLayerRepository layerRepository,
            CostTransactionRepository transactionRepository,
            TenantContextPort tenantContextPort
    ) {
        this.layerRepository = layerRepository;
        this.transactionRepository = transactionRepository;
        this.tenantContextPort = tenantContextPort;
    }

    @Override
    @Transactional
    public CostLayerView createLayer(CreateCostLayerCommand command) {
        tenantContextPort.applyTransactionTenantContext(command.companyId());
        CostLayerSourceType sourceType = parseSourceType(command.sourceType());
        Instant now = Instant.now();
        Instant acquiredAt = command.acquiredAt() != null ? command.acquiredAt() : now;
        Instant receivedAt = command.receivedAt() != null ? command.receivedAt() : now;

        FifoCostLayerEntity layer = layerRepository.saveAndFlush(new FifoCostLayerEntity(
                command.companyId(),
                command.warehouseId(),
                command.productVariantId(),
                command.batchId(),
                sourceType,
                command.sourceReferenceId(),
                command.sourceReferenceCode(),
                command.originCostLayerId(),
                command.parentCostLayerId(),
                command.unitCost(),
                command.currency(),
                command.quantity(),
                acquiredAt,
                receivedAt
        ));

        CostTransactionType txType = sourceType == CostLayerSourceType.TRANSFER_IN
                ? CostTransactionType.TRANSFER_IN
                : CostTransactionType.LAYER_CREATED;
        transactionRepository.save(new CostTransactionEntity(
                command.companyId(),
                command.warehouseId(),
                command.productVariantId(),
                layer.getId(),
                command.inventoryMovementId(),
                txType,
                layer.getInitialQuantity(),
                layer.getUnitCost(),
                layer.getCurrency(),
                sourceType.name(),
                command.sourceReferenceId(),
                receivedAt
        ));

        return toLayerView(layer);
    }

    @Override
    @Transactional
    public FifoConsumptionResult consumeFifo(ConsumeFifoCommand command) {
        tenantContextPort.applyTransactionTenantContext(command.companyId());
        BigDecimal requested = MoneyConstants.normalizeStorageAmount(command.quantity());
        if (requested == null || requested.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessRuleException("INVALID_QUANTITY", "Consumption quantity must be positive");
        }

        CostTransactionType txType = parseTransactionType(command.transactionType());
        Instant occurredAt = command.occurredAt() != null ? command.occurredAt() : Instant.now();

        List<FifoCostLayerEntity> activeLayers = layerRepository.findActiveLayersForFifoUpdate(
                command.companyId(),
                command.warehouseId(),
                command.productVariantId(),
                CostLayerStatus.ACTIVE
        );

        List<FifoCostLayerEntity> orderedCandidates = prioritizeCandidates(
                activeLayers,
                command.preferredCostLayerId(),
                command.batchId()
        );

        BigDecimal remaining = requested;
        BigDecimal totalCost = BigDecimal.ZERO;
        String currency = MoneyConstants.DEFAULT_CURRENCY_CODE;
        List<ConsumedCostSlice> slices = new ArrayList<>();

        for (FifoCostLayerEntity layer : orderedCandidates) {
            if (remaining.compareTo(BigDecimal.ZERO) <= 0) {
                break;
            }
            BigDecimal taken = layer.consume(remaining);
            if (taken.compareTo(BigDecimal.ZERO) <= 0) {
                continue;
            }
            currency = layer.getCurrency();
            BigDecimal sliceCost = MoneyConstants.normalizeStorageAmount(taken.multiply(layer.getUnitCost()));
            totalCost = MoneyConstants.normalizeStorageAmount(totalCost.add(sliceCost));
            remaining = MoneyConstants.normalizeStorageAmount(remaining.subtract(taken));

            layerRepository.save(layer);
            transactionRepository.save(new CostTransactionEntity(
                    command.companyId(),
                    command.warehouseId(),
                    command.productVariantId(),
                    layer.getId(),
                    command.inventoryMovementId(),
                    txType,
                    taken,
                    layer.getUnitCost(),
                    layer.getCurrency(),
                    command.referenceType(),
                    command.referenceId(),
                    occurredAt
            ));

            slices.add(new ConsumedCostSlice(
                    layer.getId(),
                    layer.effectiveOriginLayerId(),
                    taken,
                    layer.getUnitCost(),
                    sliceCost,
                    layer.getCurrency(),
                    layer.getAcquiredAt()
            ));
        }

        if (remaining.compareTo(BigDecimal.ZERO) > 0) {
            throw new BusinessRuleException(
                    "INSUFFICIENT_COST_LAYERS",
                    "Insufficient FIFO cost layer quantity for variant " + command.productVariantId()
                            + " in warehouse " + command.warehouseId()
            );
        }

        BigDecimal avgUnitCost = totalCost.divide(requested, MoneyConstants.DATABASE_SCALE, RoundingMode.HALF_UP);
        return new FifoConsumptionResult(requested, totalCost, avgUnitCost, currency, List.copyOf(slices));
    }

    @Override
    @Transactional
    public void recordTransferLoss(RecordTransferLossCommand command) {
        tenantContextPort.applyTransactionTenantContext(command.companyId());
        transactionRepository.save(new CostTransactionEntity(
                command.companyId(),
                command.warehouseId(),
                command.productVariantId(),
                command.sourceCostLayerId(),
                command.inventoryMovementId(),
                CostTransactionType.TRANSFER_LOSS,
                command.quantity(),
                command.unitCost(),
                command.currency(),
                "STOCK_TRANSFER",
                command.transferId(),
                command.occurredAt() != null ? command.occurredAt() : Instant.now()
        ));
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<BigDecimal> findLatestUnitCost(UUID companyId, UUID warehouseId, UUID productVariantId) {
        tenantContextPort.applyTransactionTenantContext(companyId);
        Optional<FifoCostLayerEntity> layerOpt = layerRepository
                .findTopByCompanyIdAndWarehouseIdAndProductVariantIdAndStatusInOrderByReceivedAtDescCreatedAtDesc(
                        companyId,
                        warehouseId,
                        productVariantId,
                        Set.of(CostLayerStatus.ACTIVE, CostLayerStatus.DEPLETED)
                );
        if (layerOpt.isEmpty()) {
            return Optional.empty();
        }
        FifoCostLayerEntity layer = layerOpt.get();
        if (!MoneyConstants.DEFAULT_CURRENCY_CODE.equalsIgnoreCase(layer.getCurrency())) {
            throw new BusinessRuleException(
                    "CURRENCY_MISMATCH",
                    "Historical FIFO cost layer currency " + layer.getCurrency() + " does not match required ETB currency"
            );
        }
        return Optional.of(layer.getUnitCost());
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<UUID> findSingleConsumedCostLayerId(
            UUID companyId,
            UUID warehouseId,
            UUID productVariantId,
            String referenceType,
            UUID referenceId
    ) {
        if (referenceType == null || referenceId == null) {
            return Optional.empty();
        }
        tenantContextPort.applyTransactionTenantContext(companyId);
        List<CostTransactionEntity> consumptions =
                transactionRepository.findAllByCompanyIdAndWarehouseIdAndProductVariantIdAndReferenceTypeAndReferenceIdAndTransactionType(
                        companyId,
                        warehouseId,
                        productVariantId,
                        referenceType,
                        referenceId,
                        CostTransactionType.FIFO_CONSUMPTION
                );
        List<UUID> distinctLayers = consumptions.stream()
                .map(CostTransactionEntity::getCostLayerId)
                .distinct()
                .toList();
        return distinctLayers.size() == 1 ? Optional.of(distinctLayers.get(0)) : Optional.empty();
    }

    @Override
    @Transactional(readOnly = true)
    public PagedResponse<CostLayerView> listCostLayers(
            AuthenticatedPrincipal principal,
            UUID warehouseId,
            UUID productVariantId,
            String status,
            Pageable pageable
    ) {
        UUID companyId = requireCompanyId(principal);
        tenantContextPort.applyTransactionTenantContext(companyId);
        enforceWarehouseFilterScope(principal, warehouseId);
        if (!principal.companyWideLocationAccess() && principal.allowedWarehouseIds().isEmpty()) {
            return PagedResponse.from(Page.empty(pageable));
        }

        CostLayerStatus parsedStatus = parseLayerStatus(status);
        Specification<FifoCostLayerEntity> spec = (root, query, cb) -> {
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

        return PagedResponse.from(layerRepository.findAll(spec, pageable).map(this::toLayerView));
    }

    @Override
    @Transactional(readOnly = true)
    public PagedResponse<CostTransactionView> listCostTransactions(
            AuthenticatedPrincipal principal,
            UUID warehouseId,
            UUID productVariantId,
            UUID costLayerId,
            Pageable pageable
    ) {
        UUID companyId = requireCompanyId(principal);
        tenantContextPort.applyTransactionTenantContext(companyId);
        enforceWarehouseFilterScope(principal, warehouseId);
        if (!principal.companyWideLocationAccess() && principal.allowedWarehouseIds().isEmpty()) {
            return PagedResponse.from(Page.empty(pageable));
        }

        Specification<CostTransactionEntity> spec = (root, query, cb) -> {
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
            if (costLayerId != null) {
                predicates.add(cb.equal(root.get("costLayerId"), costLayerId));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };

        return PagedResponse.from(transactionRepository.findAll(spec, pageable).map(this::toTransactionView));
    }

    private List<FifoCostLayerEntity> prioritizeCandidates(
            List<FifoCostLayerEntity> activeLayers,
            UUID preferredLayerId,
            UUID batchId
    ) {
        if (preferredLayerId == null && batchId == null) {
            return activeLayers;
        }
        List<FifoCostLayerEntity> preferred = new ArrayList<>();
        List<FifoCostLayerEntity> batchMatched = new ArrayList<>();
        List<FifoCostLayerEntity> others = new ArrayList<>();
        for (FifoCostLayerEntity layer : activeLayers) {
            if (preferredLayerId != null && preferredLayerId.equals(layer.getId())) {
                preferred.add(layer);
            } else if (batchId != null && batchId.equals(layer.getBatchId())) {
                batchMatched.add(layer);
            } else {
                others.add(layer);
            }
        }
        List<FifoCostLayerEntity> ordered = new ArrayList<>(activeLayers.size());
        ordered.addAll(preferred);
        ordered.addAll(batchMatched);
        ordered.addAll(others);
        return ordered;
    }

    private void enforceWarehouseFilterScope(AuthenticatedPrincipal principal, UUID warehouseId) {
        if (warehouseId != null
                && !principal.companyWideLocationAccess()
                && !principal.allowedWarehouseIds().contains(warehouseId)) {
            throw new ForbiddenException("LOCATION_ACCESS_DENIED", "You do not have access to this warehouse");
        }
    }

    private UUID requireCompanyId(AuthenticatedPrincipal principal) {
        if (principal == null || principal.activeCompanyId() == null) {
            throw new ForbiddenException("COMPANY_CONTEXT_REQUIRED", "An active company context is required");
        }
        return principal.activeCompanyId();
    }

    private CostLayerSourceType parseSourceType(String raw) {
        try {
            return CostLayerSourceType.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (Exception ex) {
            throw new BadRequestException("INVALID_COST_SOURCE_TYPE", "Invalid cost layer sourceType: " + raw);
        }
    }

    private CostTransactionType parseTransactionType(String raw) {
        try {
            return CostTransactionType.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (Exception ex) {
            throw new BadRequestException("INVALID_COST_TRANSACTION_TYPE", "Invalid cost transactionType: " + raw);
        }
    }

    private CostLayerStatus parseLayerStatus(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return CostLayerStatus.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException("INVALID_COST_LAYER_STATUS", "Invalid cost layer status: " + raw);
        }
    }

    private CostLayerView toLayerView(FifoCostLayerEntity entity) {
        return new CostLayerView(
                entity.getId(),
                entity.getCompanyId(),
                entity.getWarehouseId(),
                entity.getProductVariantId(),
                entity.getBatchId(),
                entity.getSourceType().name(),
                entity.getSourceReferenceId(),
                entity.getSourceReferenceCode(),
                entity.effectiveOriginLayerId(),
                entity.getParentCostLayerId(),
                entity.getUnitCost(),
                entity.getCurrency(),
                entity.getInitialQuantity(),
                entity.getRemainingQuantity(),
                entity.getAcquiredAt(),
                entity.getReceivedAt(),
                entity.getStatus().name()
        );
    }

    private CostTransactionView toTransactionView(CostTransactionEntity entity) {
        return new CostTransactionView(
                entity.getId(),
                entity.getCompanyId(),
                entity.getWarehouseId(),
                entity.getProductVariantId(),
                entity.getCostLayerId(),
                entity.getInventoryMovementId(),
                entity.getTransactionType().name(),
                entity.getQuantity(),
                entity.getUnitCost(),
                entity.getTotalCost(),
                entity.getCurrency(),
                entity.getReferenceType(),
                entity.getReferenceId(),
                entity.getOccurredAt()
        );
    }
}

