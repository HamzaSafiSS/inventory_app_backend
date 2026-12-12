package com.company.inventory.inventory.application;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Public cross-module application contract of the {@code inventory} module.
 * Used by future Procurement (Phase 9), Orders (Phase 10), Fulfillment (Phase 11),
 * and Returns (Phase 13) modules without accessing internal repositories.
 */
public interface InventoryOperationsPort {

    MovementView receiveStock(ReceiveStockCommand command);

    MovementView receiveInspectedGoods(ReceiveInspectedGoodsCommand command);

    MovementView dispatchStock(DispatchStockCommand command);

    ReservationView reserveStock(ReserveStockCommand command);

    ReservationView releaseReservation(
            UUID companyId,
            UUID reservationId,
            String reason,
            UUID actorUserId,
            String actorType,
            String ipAddress
    );

    int expireStaleReservations(UUID companyId, UUID actorUserId, String actorType);

    List<UUID> expireStaleOrderReservations(UUID companyId, UUID actorUserId, String actorType);

    Optional<ReservationView> findReservation(UUID companyId, UUID reservationId);

    Optional<UUID> findBatchIdByNumber(
            UUID companyId,
            UUID warehouseId,
            UUID productVariantId,
            String batchNumber
    );

    AvailabilityView checkAvailability(UUID companyId, UUID warehouseId, UUID productVariantId);

    /**
     * Receives inspected returned goods into the receiving warehouse, recording a
     * {@code RETURN_RECEIPT} movement and creating a {@code RETURN_RESTOCK} FIFO layer at the
     * original consumed acquisition cost. Damaged and quarantined quantities stay unavailable
     * for sale.
     */
    MovementView receiveReturnedGoods(ReceiveReturnedGoodsCommand command);

    /**
     * Resolves the original consumed acquisition cost of the goods dispatched for a sales order
     * line, derived from the recorded {@code DISPATCH} movements. Used to restock returns at the
     * original cost rather than the current replacement cost.
     */
    Optional<OriginalDispatchCostView> findOriginalDispatchCost(
            UUID companyId,
            UUID salesOrderId,
            UUID warehouseId,
            UUID productVariantId
    );

    record ReceiveStockCommand(
            UUID companyId,
            UUID warehouseId,
            UUID productVariantId,
            BigDecimal quantity,
            BigDecimal unitCost,
            String currency,
            String costSourceType,
            String batchNumber,
            LocalDate manufactureDate,
            LocalDate expiryDate,
            List<String> serialNumbers,
            String referenceType,
            UUID referenceId,
            String referenceCode,
            String reason,
            UUID actorUserId,
            String actorType,
            String ipAddress
    ) {
    }

    record ReceiveInspectedGoodsCommand(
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

    record ReceiveReturnedGoodsCommand(
            UUID companyId,
            UUID warehouseId,
            UUID productVariantId,
            BigDecimal acceptedQuantity,
            BigDecimal damagedQuantity,
            BigDecimal quarantinedQuantity,
            BigDecimal unitCost,
            String currency,
            UUID originCostLayerId,
            UUID costSourceReferenceId,
            String batchNumber,
            LocalDate manufactureDate,
            LocalDate expiryDate,
            List<String> acceptedSerialNumbers,
            List<String> damagedSerialNumbers,
            List<String> quarantinedSerialNumbers,
            UUID referenceId,
            String referenceCode,
            String reason,
            UUID actorUserId,
            String actorType,
            String ipAddress
    ) {
    }

    record OriginalDispatchCostView(
            UUID companyId,
            UUID salesOrderId,
            UUID warehouseId,
            UUID productVariantId,
            BigDecimal dispatchedQuantity,
            BigDecimal totalCost,
            BigDecimal unitCost,
            String currency,
            UUID originCostLayerId
    ) {
    }

    record DispatchStockCommand(
            UUID companyId,
            UUID warehouseId,
            UUID productVariantId,
            UUID reservationId,
            UUID batchId,
            BigDecimal quantity,
            List<String> serialNumbers,
            String referenceType,
            UUID referenceId,
            String referenceCode,
            String reason,
            UUID actorUserId,
            String actorType,
            String ipAddress
    ) {
    }

    record ReservationLineInput(
            UUID warehouseId,
            UUID productVariantId,
            UUID batchId,
            BigDecimal quantity,
            List<String> serialNumbers
    ) {
    }

    record ReserveStockCommand(
            UUID companyId,
            String reservationReference,
            String referenceType,
            UUID referenceId,
            String reservationPolicy,
            Instant expiresAt,
            List<ReservationLineInput> lines,
            UUID actorUserId,
            String actorType,
            String ipAddress
    ) {
    }

    record AvailabilityView(
            UUID companyId,
            UUID warehouseId,
            UUID productVariantId,
            BigDecimal onHandQuantity,
            BigDecimal reservedQuantity,
            BigDecimal damagedQuantity,
            BigDecimal quarantinedQuantity,
            BigDecimal expiredQuantity,
            BigDecimal eligibleOnHandQuantity,
            BigDecimal availableQuantity,
            BigDecimal inTransitQuantity
    ) {
    }

    record MovementView(
            UUID id,
            UUID companyId,
            UUID warehouseId,
            UUID productVariantId,
            String movementType,
            BigDecimal quantity,
            BigDecimal balanceBeforeOnHand,
            BigDecimal balanceAfterOnHand,
            BigDecimal reservedBefore,
            BigDecimal reservedAfter,
            BigDecimal unitCost,
            BigDecimal totalCost,
            String currency,
            UUID batchId,
            String batchNumber,
            LocalDate expiryDate,
            List<String> serialNumbers,
            String referenceType,
            UUID referenceId,
            String referenceCode,
            String reason,
            UUID actorUserId,
            String actorType,
            Instant occurredAt
    ) {
    }

    record ReservationItemView(
            UUID id,
            UUID warehouseId,
            UUID productVariantId,
            UUID batchId,
            BigDecimal requestedQuantity,
            BigDecimal reservedQuantity,
            BigDecimal fulfilledQuantity,
            BigDecimal releasedQuantity,
            BigDecimal remainingReservedQuantity,
            List<String> serialNumbers
    ) {
    }

    record ReservationView(
            UUID id,
            UUID companyId,
            String reservationReference,
            String referenceType,
            UUID referenceId,
            String reservationPolicy,
            String status,
            Instant expiresAt,
            Instant releasedAt,
            String releaseReason,
            List<ReservationItemView> items,
            Instant createdAt
    ) {
    }
}

