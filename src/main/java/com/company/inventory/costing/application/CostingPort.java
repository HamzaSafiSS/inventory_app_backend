package com.company.inventory.costing.application;

import com.company.inventory.common.api.PagedResponse;
import com.company.inventory.common.application.security.AuthenticatedPrincipal;
import org.springframework.data.domain.Pageable;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Public application interface of the {@code costing} module for per-warehouse, per-variant
 * FIFO cost-layer management, cost lineage preservation, and COGS consumption tracking.
 */
public interface CostingPort {

    CostLayerView createLayer(CreateCostLayerCommand command);

    FifoConsumptionResult consumeFifo(ConsumeFifoCommand command);

    void recordTransferLoss(RecordTransferLossCommand command);

    Optional<BigDecimal> findLatestUnitCost(UUID companyId, UUID warehouseId, UUID productVariantId);

    /**
     * Resolves the single FIFO cost layer consumed by movements matching the supplied reference.
     * Returns an empty result when zero or more than one layer was consumed, so callers preserve
     * origin lineage only when it is unambiguous.
     */
    Optional<UUID> findSingleConsumedCostLayerId(
            UUID companyId,
            UUID warehouseId,
            UUID productVariantId,
            String referenceType,
            UUID referenceId
    );

    PagedResponse<CostLayerView> listCostLayers(
            AuthenticatedPrincipal principal,
            UUID warehouseId,
            UUID productVariantId,
            String status,
            Pageable pageable
    );

    PagedResponse<CostTransactionView> listCostTransactions(
            AuthenticatedPrincipal principal,
            UUID warehouseId,
            UUID productVariantId,
            UUID costLayerId,
            Pageable pageable
    );

    record CreateCostLayerCommand(
            UUID companyId,
            UUID warehouseId,
            UUID productVariantId,
            UUID batchId,
            String sourceType,
            UUID sourceReferenceId,
            String sourceReferenceCode,
            UUID originCostLayerId,
            UUID parentCostLayerId,
            UUID inventoryMovementId,
            BigDecimal unitCost,
            String currency,
            BigDecimal quantity,
            Instant acquiredAt,
            Instant receivedAt
    ) {
    }

    record ConsumeFifoCommand(
            UUID companyId,
            UUID warehouseId,
            UUID productVariantId,
            UUID batchId,
            UUID preferredCostLayerId,
            BigDecimal quantity,
            String transactionType,
            UUID inventoryMovementId,
            String referenceType,
            UUID referenceId,
            Instant occurredAt
    ) {
    }

    record RecordTransferLossCommand(
            UUID companyId,
            UUID warehouseId,
            UUID productVariantId,
            UUID sourceCostLayerId,
            UUID inventoryMovementId,
            BigDecimal quantity,
            BigDecimal unitCost,
            String currency,
            UUID transferId,
            Instant occurredAt
    ) {
    }

    record ConsumedCostSlice(
            UUID costLayerId,
            UUID originCostLayerId,
            BigDecimal quantity,
            BigDecimal unitCost,
            BigDecimal totalCost,
            String currency,
            Instant acquiredAt
    ) {
    }

    record FifoConsumptionResult(
            BigDecimal totalQuantity,
            BigDecimal totalCost,
            BigDecimal weightedAverageUnitCost,
            String currency,
            List<ConsumedCostSlice> slices
    ) {
    }

    record CostLayerView(
            UUID id,
            UUID companyId,
            UUID warehouseId,
            UUID productVariantId,
            UUID batchId,
            String sourceType,
            UUID sourceReferenceId,
            String sourceReferenceCode,
            UUID originCostLayerId,
            UUID parentCostLayerId,
            BigDecimal unitCost,
            String currency,
            BigDecimal initialQuantity,
            BigDecimal remainingQuantity,
            Instant acquiredAt,
            Instant receivedAt,
            String status
    ) {
    }

    record CostTransactionView(
            UUID id,
            UUID companyId,
            UUID warehouseId,
            UUID productVariantId,
            UUID costLayerId,
            UUID inventoryMovementId,
            String transactionType,
            BigDecimal quantity,
            BigDecimal unitCost,
            BigDecimal totalCost,
            String currency,
            String referenceType,
            UUID referenceId,
            Instant occurredAt
    ) {
    }
}

