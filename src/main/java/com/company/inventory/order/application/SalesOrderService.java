package com.company.inventory.order.application;

import com.company.inventory.common.api.PagedResponse;
import com.company.inventory.common.application.security.AuthenticatedPrincipal;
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
import java.util.List;
import java.util.UUID;

public interface SalesOrderService {

    PagedResponse<SalesOrderView> listOrders(
            AuthenticatedPrincipal principal,
            UUID customerId,
            UUID warehouseId,
            String status,
            String orderSource,
            String search,
            Pageable pageable
    );

    SalesOrderDetailView getOrder(AuthenticatedPrincipal principal, UUID orderId);

    AllocationSuggestionView suggestWarehouseAllocation(
            AuthenticatedPrincipal principal,
            SuggestAllocationCommand command
    );

    SalesOrderDetailView createOrder(
            AuthenticatedPrincipal principal,
            CreateSalesOrderCommand command,
            String ipAddress
    );

    SalesOrderDetailView submitOrder(
            AuthenticatedPrincipal principal,
            UUID orderId,
            String notes,
            String ipAddress
    );

    SalesOrderDetailView confirmOrder(
            AuthenticatedPrincipal principal,
            UUID orderId,
            String notes,
            String ipAddress
    );

    SalesOrderDetailView cancelOrder(
            AuthenticatedPrincipal principal,
            UUID orderId,
            String reason,
            String ipAddress
    );

    int expireStaleOnlineOrders(AuthenticatedPrincipal principal, String ipAddress);

    // Customer Portal endpoints
    PagedResponse<SalesOrderView> listPortalOrders(AuthenticatedPrincipal principal, Pageable pageable);

    SalesOrderDetailView getPortalOrder(AuthenticatedPrincipal principal, UUID orderId);

    SalesOrderDetailView createPortalOrder(
            AuthenticatedPrincipal principal,
            CreatePortalOrderCommand command,
            String ipAddress
    );

    SalesOrderDetailView confirmPortalOrder(
            AuthenticatedPrincipal principal,
            UUID orderId,
            String ipAddress
    );

    SalesOrderDetailView cancelPortalOrder(
            AuthenticatedPrincipal principal,
            UUID orderId,
            String reason,
            String ipAddress
    );

    record AllocationRequestLine(
            @NotNull(message = "productVariantId is required") UUID productVariantId,
            @NotNull(message = "quantity is required")
            @DecimalMin(value = "0.0001", message = "quantity must be greater than zero")
            BigDecimal quantity,
            UUID preferredWarehouseId
    ) {
    }

    record SuggestAllocationCommand(
            @NotEmpty(message = "At least one line is required") @Valid List<AllocationRequestLine> lines
    ) {
    }

    record SuggestedWarehouseSlice(
            UUID warehouseId,
            String warehouseCode,
            String warehouseName,
            BigDecimal availableQuantity,
            BigDecimal allocatedQuantity
    ) {
    }

    record AllocationLineSuggestion(
            UUID productVariantId,
            BigDecimal requestedQuantity,
            BigDecimal totalAllocatedQuantity,
            boolean fullySatisfiable,
            List<SuggestedWarehouseSlice> allocations
    ) {
    }

    record AllocationSuggestionView(
            boolean allLinesFullySatisfiable,
            List<AllocationLineSuggestion> lines
    ) {
    }

    record OrderLineInput(
            @NotNull(message = "productVariantId is required") UUID productVariantId,
            UUID warehouseId,
            @NotNull(message = "quantity is required")
            @DecimalMin(value = "0.0001", message = "quantity must be greater than zero")
            BigDecimal quantity,
            @DecimalMin(value = "0.0", inclusive = true, message = "unitPrice must not be negative")
            BigDecimal unitPrice,
            String discountType,
            @DecimalMin(value = "0.0", inclusive = true, message = "discountValue must not be negative")
            BigDecimal discountValue,
            @Size(max = 1000) String notes
    ) {
    }

    record CreateSalesOrderCommand(
            @NotBlank(message = "orderNumber is required") @Size(max = 80) String orderNumber,
            String orderSource,
            @Size(max = 80) String externalSourceName,
            @Size(max = 120) String externalOrderReference,
            @NotNull(message = "customerId is required") UUID customerId,
            UUID deliveryAddressId,
            UUID primaryWarehouseId,
            @Pattern(regexp = "^$|^[A-Za-z]{3}$", message = "Currency code must be a 3-letter ISO code")
            String currency,
            String orderDiscountType,
            @DecimalMin(value = "0.0", inclusive = true, message = "orderDiscountValue must not be negative")
            BigDecimal orderDiscountValue,
            @DecimalMin(value = "0.0", inclusive = true, message = "shippingCharge must not be negative")
            BigDecimal shippingCharge,
            Boolean taxExempt,
            Boolean confirmImmediately,
            @Size(max = 2000) String notes,
            @NotEmpty(message = "At least one order item is required") @Valid List<OrderLineInput> items
    ) {
    }

    record PortalOrderLineInput(
            @NotNull(message = "productVariantId is required") UUID productVariantId,
            @NotNull(message = "quantity is required")
            @DecimalMin(value = "0.0001", message = "quantity must be greater than zero")
            BigDecimal quantity,
            UUID preferredWarehouseId,
            @Size(max = 1000) String notes
    ) {
    }

    record CreatePortalOrderCommand(
            @NotBlank(message = "orderNumber is required") @Size(max = 80) String orderNumber,
            @NotNull(message = "customerId is required") UUID customerId,
            UUID deliveryAddressId,
            @DecimalMin(value = "0.0", inclusive = true, message = "shippingCharge must not be negative")
            BigDecimal shippingCharge,
            Boolean confirmImmediately,
            @Size(max = 2000) String notes,
            @NotEmpty(message = "At least one order item is required") @Valid List<PortalOrderLineInput> items
    ) {
    }

    record OrderActionNoteCommand(@Size(max = 2000) String notes, @Size(max = 2000) String reason) {
    }

    record SalesOrderView(
            UUID id,
            UUID companyId,
            String orderNumber,
            String orderSource,
            UUID customerId,
            String customerNameSnapshot,
            UUID primaryWarehouseId,
            String currency,
            BigDecimal totalPayableAmount,
            BigDecimal paidAmount,
            BigDecimal outstandingBalance,
            String status,
            Instant reservationExpiresAt,
            Instant createdAt
    ) {
    }

    record SalesOrderItemView(
            UUID id,
            UUID productVariantId,
            UUID warehouseId,
            String skuSnapshot,
            String productNameSnapshot,
            String variantNameSnapshot,
            BigDecimal orderedQuantity,
            BigDecimal dispatchedQuantity,
            BigDecimal deliveredQuantity,
            BigDecimal unitPrice,
            String discountType,
            BigDecimal discountValue,
            BigDecimal discountAmount,
            BigDecimal lineSubtotal,
            BigDecimal lineNetAmount,
            String notes
    ) {
    }

    record OrderStatusHistoryView(
            UUID id,
            String fromStatus,
            String toStatus,
            String reason,
            UUID actorUserId,
            String actorType,
            Instant occurredAt
    ) {
    }

    record SalesOrderDetailView(
            UUID id,
            UUID companyId,
            String orderNumber,
            String orderSource,
            String externalSourceName,
            String externalOrderReference,
            UUID customerId,
            UUID customerAccountId,
            String customerNameSnapshot,
            UUID deliveryAddressId,
            String deliveryAddressSnapshot,
            UUID primaryWarehouseId,
            String currency,
            BigDecimal subtotalAmount,
            BigDecimal itemDiscountTotal,
            String orderDiscountType,
            BigDecimal orderDiscountValue,
            BigDecimal orderDiscountAmount,
            BigDecimal shippingCharge,
            boolean taxExempt,
            String taxLabelSnapshot,
            BigDecimal taxRatePercentSnapshot,
            BigDecimal taxableAmount,
            BigDecimal taxAmount,
            BigDecimal totalPayableAmount,
            BigDecimal paidAmount,
            BigDecimal outstandingBalance,
            String status,
            UUID reservationId,
            String reservationPolicySnapshot,
            Instant reservationExpiresAt,
            UUID createdByUserId,
            Instant submittedAt,
            UUID confirmedByUserId,
            Instant confirmedAt,
            UUID cancelledByUserId,
            Instant cancelledAt,
            String cancellationReason,
            String notes,
            List<SalesOrderItemView> items,
            List<OrderStatusHistoryView> statusHistory,
            Instant createdAt
    ) {
    }
}

