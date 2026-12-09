package com.company.inventory.procurement.application;

import com.company.inventory.common.api.PagedResponse;
import com.company.inventory.common.application.security.AuthenticatedPrincipal;
import com.company.inventory.procurement.application.PurchaseRequestService.ApprovalHistoryView;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.data.domain.Pageable;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public interface PurchaseOrderService {

    PagedResponse<PurchaseOrderView> listOrders(
            AuthenticatedPrincipal principal,
            UUID supplierId,
            UUID warehouseId,
            String status,
            String search,
            Pageable pageable
    );

    PurchaseOrderDetailView getOrder(AuthenticatedPrincipal principal, UUID purchaseOrderId);

    PurchaseOrderTrackingView getOrderTracking(AuthenticatedPrincipal principal, UUID purchaseOrderId);

    PurchaseOrderDetailView createOrder(
            AuthenticatedPrincipal principal,
            CreatePurchaseOrderCommand command,
            String ipAddress
    );

    PurchaseOrderDetailView updateOrder(
            AuthenticatedPrincipal principal,
            UUID purchaseOrderId,
            UpdatePurchaseOrderCommand command,
            String ipAddress
    );

    PurchaseOrderDetailView submitOrder(
            AuthenticatedPrincipal principal,
            UUID purchaseOrderId,
            String notes,
            String ipAddress
    );

    PurchaseOrderDetailView approveOrder(
            AuthenticatedPrincipal principal,
            UUID purchaseOrderId,
            String notes,
            String ipAddress
    );

    PurchaseOrderDetailView rejectOrder(
            AuthenticatedPrincipal principal,
            UUID purchaseOrderId,
            String reason,
            String ipAddress
    );

    PurchaseOrderDetailView cancelOrder(
            AuthenticatedPrincipal principal,
            UUID purchaseOrderId,
            String reason,
            String ipAddress
    );

    record PurchaseOrderLineCommand(
            @NotNull(message = "productVariantId is required") UUID productVariantId,
            @NotNull(message = "orderedQuantity is required")
            @DecimalMin(value = "0.0001", message = "orderedQuantity must be greater than zero")
            BigDecimal orderedQuantity,
            @DecimalMin(value = "0.0", inclusive = true, message = "unitPrice must not be negative")
            BigDecimal unitPrice,
            @Size(max = 1000) String notes
    ) {
    }

    record CreatePurchaseOrderCommand(
            @NotBlank(message = "poNumber is required") @Size(max = 80) String poNumber,
            @NotNull(message = "supplierId is required") UUID supplierId,
            @NotNull(message = "warehouseId is required") UUID warehouseId,
            @Pattern(regexp = "^$|^[A-Za-z]{3}$", message = "Currency code must be a 3-letter ISO code")
            String currency,
            LocalDate expectedDeliveryDate,
            @Size(max = 2000) String notes,
            @NotEmpty(message = "At least one line item is required") @Valid List<PurchaseOrderLineCommand> items
    ) {
    }

    record UpdatePurchaseOrderCommand(
            LocalDate expectedDeliveryDate,
            @Size(max = 2000) String notes,
            @Valid List<PurchaseOrderLineCommand> items
    ) {
    }

    record PurchaseOrderView(
            UUID id,
            UUID companyId,
            String poNumber,
            UUID supplierId,
            UUID warehouseId,
            UUID purchaseRequestId,
            String supplierCodeSnapshot,
            String supplierNameSnapshot,
            String currency,
            BigDecimal subtotalAmount,
            BigDecimal totalAmount,
            LocalDate expectedDeliveryDate,
            String status,
            Instant createdAt
    ) {
    }

    record PurchaseOrderItemView(
            UUID id,
            UUID purchaseRequestItemId,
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
            BigDecimal unitPrice,
            BigDecimal lineTotal,
            String notes
    ) {
    }

    record ReceiptProgressSummaryView(
            UUID goodsReceiptId,
            String receiptNumber,
            String supplierDeliveryNote,
            String inspectionStatus,
            UUID receivedByUserId,
            UUID inspectedByUserId,
            Instant receivedAt
    ) {
    }

    record PurchaseOrderDetailView(
            UUID id,
            UUID companyId,
            String poNumber,
            UUID supplierId,
            UUID warehouseId,
            UUID purchaseRequestId,
            String supplierCodeSnapshot,
            String supplierNameSnapshot,
            String currency,
            BigDecimal subtotalAmount,
            BigDecimal totalAmount,
            LocalDate expectedDeliveryDate,
            String status,
            boolean approvalRequiredSnapshot,
            UUID createdByUserId,
            Instant submittedAt,
            UUID approvedByUserId,
            Instant approvedAt,
            UUID rejectedByUserId,
            Instant rejectedAt,
            String rejectionReason,
            UUID cancelledByUserId,
            Instant cancelledAt,
            String cancellationReason,
            String notes,
            List<PurchaseOrderItemView> items,
            List<ApprovalHistoryView> approvalHistory,
            List<ReceiptProgressSummaryView> receipts,
            Instant createdAt
    ) {
    }

    record PurchaseOrderTrackingView(
            UUID purchaseOrderId,
            String poNumber,
            String status,
            UUID warehouseId,
            BigDecimal totalOrderedQuantity,
            BigDecimal totalReceivedQuantity,
            BigDecimal totalOutstandingQuantity,
            BigDecimal totalRejectedQuantity,
            BigDecimal totalShortDeliveredQuantity,
            List<PurchaseOrderItemView> items,
            List<ReceiptProgressSummaryView> receipts
    ) {
    }
}

