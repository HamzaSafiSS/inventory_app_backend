package com.company.inventory.procurement.application;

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

public interface GoodsReceiptService {

    PagedResponse<GoodsReceiptView> listReceipts(
            AuthenticatedPrincipal principal,
            UUID purchaseOrderId,
            UUID supplierId,
            UUID warehouseId,
            String search,
            Pageable pageable
    );

    GoodsReceiptView getReceipt(AuthenticatedPrincipal principal, UUID receiptId);

    GoodsReceiptView createReceipt(
            AuthenticatedPrincipal principal,
            CreateGoodsReceiptCommand command,
            String ipAddress
    );

    PagedResponse<ReceivablePurchaseOrderView> listReceivableOrders(
            AuthenticatedPrincipal principal,
            UUID supplierId,
            UUID warehouseId,
            String search,
            Pageable pageable
    );

    ReceivablePurchaseOrderDetailView getReceivableOrder(
            AuthenticatedPrincipal principal,
            UUID purchaseOrderId
    );

    record GoodsReceiptLineCommand(
            @NotNull(message = "purchaseOrderItemId is required") UUID purchaseOrderItemId,
            @DecimalMin(value = "0.0", inclusive = true, message = "acceptedQuantity must not be negative")
            BigDecimal acceptedQuantity,
            @DecimalMin(value = "0.0", inclusive = true, message = "damagedQuantity must not be negative")
            BigDecimal damagedQuantity,
            @DecimalMin(value = "0.0", inclusive = true, message = "quarantinedQuantity must not be negative")
            BigDecimal quarantinedQuantity,
            @DecimalMin(value = "0.0", inclusive = true, message = "rejectedQuantity must not be negative")
            BigDecimal rejectedQuantity,
            @DecimalMin(value = "0.0", inclusive = true, message = "shortDeliveredQuantity must not be negative")
            BigDecimal shortDeliveredQuantity,
            @Size(max = 100) String batchNumber,
            LocalDate manufactureDate,
            LocalDate expiryDate,
            List<String> acceptedSerialNumbers,
            List<String> damagedSerialNumbers,
            List<String> quarantinedSerialNumbers,
            @Size(max = 1000) String discrepancyReason
    ) {
    }

    record CreateGoodsReceiptCommand(
            @NotBlank(message = "receiptNumber is required") @Size(max = 80) String receiptNumber,
            @NotNull(message = "purchaseOrderId is required") UUID purchaseOrderId,
            UUID warehouseId,
            @Size(max = 120) String supplierDeliveryNote,
            UUID inspectedByUserId,
            @Size(max = 2000) String notes,
            @NotEmpty(message = "At least one receipt line is required") @Valid List<GoodsReceiptLineCommand> items
    ) {
    }

    record GoodsReceiptItemView(
            UUID id,
            UUID purchaseOrderItemId,
            UUID productVariantId,
            BigDecimal acceptedQuantity,
            BigDecimal damagedQuantity,
            BigDecimal quarantinedQuantity,
            BigDecimal rejectedQuantity,
            BigDecimal shortDeliveredQuantity,
            BigDecimal unitCost,
            String currency,
            String batchNumber,
            LocalDate manufactureDate,
            LocalDate expiryDate,
            List<String> acceptedSerialNumbers,
            List<String> damagedSerialNumbers,
            List<String> quarantinedSerialNumbers,
            String inspectionOutcome,
            String discrepancyReason,
            UUID inventoryMovementId
    ) {
    }

    record GoodsReceiptView(
            UUID id,
            UUID companyId,
            String receiptNumber,
            UUID purchaseOrderId,
            UUID supplierId,
            UUID warehouseId,
            String supplierDeliveryNote,
            UUID receivedByUserId,
            UUID inspectedByUserId,
            Instant receivedAt,
            String inspectionStatus,
            String notes,
            List<GoodsReceiptItemView> items,
            Instant createdAt
    ) {
    }

    record ReceivablePurchaseOrderView(
            UUID id,
            UUID companyId,
            String poNumber,
            UUID supplierId,
            UUID warehouseId,
            String supplierCodeSnapshot,
            String supplierNameSnapshot,
            LocalDate expectedDeliveryDate,
            String status,
            Instant createdAt
    ) {
    }

    record ReceivablePurchaseOrderItemView(
            UUID id,
            UUID productVariantId,
            String skuSnapshot,
            String supplierSkuSnapshot,
            String productNameSnapshot,
            String variantNameSnapshot,
            BigDecimal orderedQuantity,
            BigDecimal receivedQuantity,
            BigDecimal outstandingQuantity,
            BigDecimal rejectedQuantity,
            BigDecimal shortDeliveredQuantity,
            String notes
    ) {
    }

    record ReceivablePurchaseOrderDetailView(
            UUID id,
            UUID companyId,
            String poNumber,
            UUID supplierId,
            UUID warehouseId,
            String supplierCodeSnapshot,
            String supplierNameSnapshot,
            LocalDate expectedDeliveryDate,
            String status,
            String notes,
            List<ReceivablePurchaseOrderItemView> items,
            Instant createdAt
    ) {
    }
}

