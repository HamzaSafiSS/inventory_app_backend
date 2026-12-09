package com.company.inventory.inventory.application;

import com.company.inventory.common.api.PagedResponse;
import com.company.inventory.common.application.security.AuthenticatedPrincipal;
import com.company.inventory.inventory.application.InventoryOperationsPort.AvailabilityView;
import com.company.inventory.inventory.application.InventoryOperationsPort.MovementView;
import com.company.inventory.inventory.application.InventoryOperationsPort.ReservationView;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.data.domain.Pageable;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Public REST-facing application interface for inventory positions, movements, reservations,
 * adjustments, and physical stock counts.
 */
public interface InventoryService {

    PagedResponse<InventoryBalanceView> listBalances(
            AuthenticatedPrincipal principal,
            UUID warehouseId,
            UUID productVariantId,
            Pageable pageable
    );

    InventoryBalanceView getBalance(AuthenticatedPrincipal principal, UUID warehouseId, UUID productVariantId);

    AvailabilityView getAvailability(AuthenticatedPrincipal principal, UUID warehouseId, UUID productVariantId);

    PagedResponse<InventoryBatchView> listBatches(
            AuthenticatedPrincipal principal,
            UUID warehouseId,
            UUID productVariantId,
            String status,
            Pageable pageable
    );

    PagedResponse<InventorySerialItemView> listSerialItems(
            AuthenticatedPrincipal principal,
            UUID warehouseId,
            UUID productVariantId,
            String status,
            Pageable pageable
    );

    PagedResponse<MovementView> listMovements(
            AuthenticatedPrincipal principal,
            MovementFilterCriteria criteria,
            Pageable pageable
    );

    MovementView receiveStock(
            AuthenticatedPrincipal principal,
            ReceiveStockApiCommand command,
            String ipAddress
    );

    PagedResponse<ReservationView> listReservations(
            AuthenticatedPrincipal principal,
            UUID warehouseId,
            String status,
            Pageable pageable
    );

    ReservationView getReservation(AuthenticatedPrincipal principal, UUID reservationId);

    ReservationView createReservation(
            AuthenticatedPrincipal principal,
            CreateReservationApiCommand command,
            String ipAddress
    );

    ReservationView releaseReservation(
            AuthenticatedPrincipal principal,
            UUID reservationId,
            String reason,
            String ipAddress
    );

    int expireStaleReservations(AuthenticatedPrincipal principal, String ipAddress);

    PagedResponse<StockAdjustmentView> listAdjustments(
            AuthenticatedPrincipal principal,
            UUID warehouseId,
            UUID productVariantId,
            Pageable pageable
    );

    StockAdjustmentView createAdjustment(
            AuthenticatedPrincipal principal,
            CreateAdjustmentCommand command,
            String ipAddress
    );

    PagedResponse<StockCountView> listStockCounts(
            AuthenticatedPrincipal principal,
            UUID warehouseId,
            String status,
            Pageable pageable
    );

    StockCountView createStockCount(
            AuthenticatedPrincipal principal,
            CreateStockCountCommand command,
            String ipAddress
    );

    StockCountView getStockCount(AuthenticatedPrincipal principal, UUID stockCountId);

    StockCountView completeStockCount(
            AuthenticatedPrincipal principal,
            UUID stockCountId,
            CompleteStockCountCommand command,
            String ipAddress
    );

    // Commands
    record ReceiveStockApiCommand(
            @NotNull(message = "warehouseId is required") UUID warehouseId,
            @NotNull(message = "productVariantId is required") UUID productVariantId,
            @NotNull(message = "quantity is required")
            @DecimalMin(value = "0.0001", inclusive = true, message = "quantity must be positive")
            BigDecimal quantity,
            @NotNull(message = "unitCost is required")
            @DecimalMin(value = "0.0", inclusive = true, message = "unitCost must not be negative")
            BigDecimal unitCost,
            @Size(max = 3) String currency,
            @Size(max = 100) String batchNumber,
            LocalDate manufactureDate,
            LocalDate expiryDate,
            List<@NotBlank String> serialNumbers,
            @Size(max = 100) String referenceCode,
            @Size(max = 1000) String reason
    ) {
    }

    record ReservationLineRequest(
            @NotNull(message = "warehouseId is required") UUID warehouseId,
            @NotNull(message = "productVariantId is required") UUID productVariantId,
            UUID batchId,
            @NotNull(message = "quantity is required")
            @DecimalMin(value = "0.0001", inclusive = true, message = "quantity must be positive")
            BigDecimal quantity,
            List<@NotBlank String> serialNumbers
    ) {
    }

    record CreateReservationApiCommand(
            @NotBlank(message = "reservationReference is required") @Size(max = 120) String reservationReference,
            @Size(max = 40) String referenceType,
            UUID referenceId,
            @Size(max = 60) String reservationPolicy,
            Instant expiresAt,
            @NotEmpty(message = "At least one reservation line is required")
            List<@Valid ReservationLineRequest> lines
    ) {
    }

    record CreateAdjustmentCommand(
            @NotNull(message = "warehouseId is required") UUID warehouseId,
            @NotNull(message = "productVariantId is required") UUID productVariantId,
            UUID batchId,
            @NotBlank(message = "adjustmentType is required") String adjustmentType,
            @NotNull(message = "quantity is required")
            @DecimalMin(value = "0.0001", inclusive = true, message = "quantity must be positive")
            BigDecimal quantity,
            @DecimalMin(value = "0.0", inclusive = true, message = "unitCost must not be negative")
            BigDecimal unitCost,
            @Size(max = 100) String batchNumber,
            LocalDate manufactureDate,
            LocalDate expiryDate,
            List<@NotBlank String> serialNumbers,
            @Size(max = 30) String sourcePool,
            @NotBlank(message = "reasonCode is required") @Size(max = 60) String reasonCode,
            @Size(max = 2000) String reasonNotes,
            @Size(max = 100) String referenceCode
    ) {
    }

    record CreateStockCountCommand(
            @NotNull(message = "warehouseId is required") UUID warehouseId,
            @NotBlank(message = "countNumber is required") @Size(max = 80) String countNumber,
            @Size(max = 2000) String notes,
            List<UUID> productVariantIds
    ) {
    }

    record StockCountLineInput(
            @NotNull(message = "itemId is required") UUID itemId,
            @NotNull(message = "countedQuantity is required")
            @DecimalMin(value = "0.0", inclusive = true, message = "countedQuantity must not be negative")
            BigDecimal countedQuantity,
            @DecimalMin(value = "0.0", inclusive = true, message = "unitCost must not be negative")
            BigDecimal unitCost,
            @Size(max = 1000) String varianceReason
    ) {
    }

    record CompleteStockCountCommand(
            Boolean applyAdjustments,
            @NotEmpty(message = "At least one counted item is required")
            List<@Valid StockCountLineInput> items
    ) {
    }

    // Views
    record InventoryBalanceView(
            UUID id,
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
            BigDecimal inTransitQuantity,
            Instant updatedAt
    ) {
    }

    record InventoryBatchView(
            UUID id,
            UUID companyId,
            UUID warehouseId,
            UUID productVariantId,
            String batchNumber,
            LocalDate manufactureDate,
            LocalDate expiryDate,
            BigDecimal onHandQuantity,
            BigDecimal reservedQuantity,
            BigDecimal damagedQuantity,
            BigDecimal quarantinedQuantity,
            BigDecimal eligibleOnHandQuantity,
            BigDecimal availableQuantity,
            String status
    ) {
    }

    record InventorySerialItemView(
            UUID id,
            UUID companyId,
            UUID warehouseId,
            UUID productVariantId,
            UUID batchId,
            String serialNumber,
            String status,
            UUID reservationId,
            UUID transferId,
            UUID costLayerId
    ) {
    }

    record StockAdjustmentView(
            UUID id,
            UUID companyId,
            UUID warehouseId,
            UUID productVariantId,
            UUID batchId,
            String adjustmentType,
            BigDecimal quantity,
            BigDecimal unitCost,
            BigDecimal totalCost,
            String currency,
            String reasonCode,
            String reasonNotes,
            String referenceCode,
            UUID movementId,
            UUID adjustedByUserId,
            Instant adjustedAt
    ) {
    }

    record StockCountItemView(
            UUID id,
            UUID productVariantId,
            UUID batchId,
            BigDecimal expectedQuantity,
            BigDecimal countedQuantity,
            BigDecimal discrepancyQuantity,
            String varianceReason,
            boolean adjustmentApplied,
            UUID movementId
    ) {
    }

    record StockCountView(
            UUID id,
            UUID companyId,
            UUID warehouseId,
            String countNumber,
            String status,
            String notes,
            UUID startedByUserId,
            UUID completedByUserId,
            Instant completedAt,
            List<StockCountItemView> items,
            Instant createdAt
    ) {
    }
}
