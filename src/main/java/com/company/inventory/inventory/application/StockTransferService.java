package com.company.inventory.inventory.application;

import com.company.inventory.common.api.PagedResponse;
import com.company.inventory.common.application.security.AuthenticatedPrincipal;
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
 * Public application interface for warehouse-to-warehouse stock transfers preserving
 * FIFO cost lineage, tracking details, partial receipts, and discrepancy recording.
 */
public interface StockTransferService {

    PagedResponse<StockTransferView> listTransfers(
            AuthenticatedPrincipal principal,
            UUID sourceWarehouseId,
            UUID destinationWarehouseId,
            String status,
            Pageable pageable
    );

    StockTransferView createTransfer(
            AuthenticatedPrincipal principal,
            CreateTransferCommand command,
            String ipAddress
    );

    StockTransferView getTransfer(AuthenticatedPrincipal principal, UUID transferId);

    StockTransferView dispatchTransfer(
            AuthenticatedPrincipal principal,
            UUID transferId,
            String ipAddress
    );

    StockTransferView receiveTransfer(
            AuthenticatedPrincipal principal,
            UUID transferId,
            ReceiveTransferCommand command,
            String ipAddress
    );

    record CreateTransferItemInput(
            @NotNull(message = "productVariantId is required") UUID productVariantId,
            UUID sourceBatchId,
            @NotNull(message = "quantity is required")
            @DecimalMin(value = "0.0001", inclusive = true, message = "quantity must be positive")
            BigDecimal quantity,
            List<@NotBlank String> serialNumbers
    ) {
    }

    record CreateTransferCommand(
            @NotBlank(message = "transferNumber is required") @Size(max = 80) String transferNumber,
            @NotNull(message = "sourceWarehouseId is required") UUID sourceWarehouseId,
            @NotNull(message = "destinationWarehouseId is required") UUID destinationWarehouseId,
            @Size(max = 2000) String notes,
            @NotEmpty(message = "At least one transfer item is required")
            List<@Valid CreateTransferItemInput> items
    ) {
    }

    record ReceiveTransferItemInput(
            @NotNull(message = "transferItemId is required") UUID transferItemId,
            @NotNull(message = "receivedQuantity is required")
            @DecimalMin(value = "0.0", inclusive = true, message = "receivedQuantity must not be negative")
            BigDecimal receivedQuantity,
            @DecimalMin(value = "0.0", inclusive = true, message = "damagedQuantity must not be negative")
            BigDecimal damagedQuantity,
            @DecimalMin(value = "0.0", inclusive = true, message = "lostQuantity must not be negative")
            BigDecimal lostQuantity,
            List<@NotBlank String> receivedSerialNumbers,
            List<@NotBlank String> damagedSerialNumbers,
            List<@NotBlank String> lostSerialNumbers,
            @Size(max = 1000) String discrepancyNotes
    ) {
    }

    record ReceiveTransferCommand(
            @NotEmpty(message = "At least one receipt line is required")
            List<@Valid ReceiveTransferItemInput> items
    ) {
    }

    record StockTransferCostSliceView(
            UUID id,
            UUID sourceCostLayerId,
            UUID originCostLayerId,
            BigDecimal unitCost,
            String currency,
            BigDecimal dispatchedQuantity,
            BigDecimal remainingInTransitQuantity,
            Instant acquiredAt,
            int sequenceOrder
    ) {
    }

    record StockTransferItemView(
            UUID id,
            UUID productVariantId,
            UUID sourceBatchId,
            String batchNumber,
            LocalDate manufactureDate,
            LocalDate expiryDate,
            BigDecimal requestedQuantity,
            BigDecimal dispatchedQuantity,
            BigDecimal receivedQuantity,
            BigDecimal damagedQuantity,
            BigDecimal lostQuantity,
            BigDecimal remainingInTransitQuantity,
            String discrepancyNotes,
            List<String> serialNumbers,
            List<StockTransferCostSliceView> costSlices
    ) {
    }

    record StockTransferView(
            UUID id,
            UUID companyId,
            String transferNumber,
            UUID sourceWarehouseId,
            UUID destinationWarehouseId,
            String status,
            String notes,
            UUID createdByUserId,
            UUID dispatchedByUserId,
            Instant dispatchedAt,
            UUID receivedByUserId,
            Instant completedAt,
            List<StockTransferItemView> items,
            Instant createdAt
    ) {
    }
}

