package com.company.inventory.returns.application;

import com.company.inventory.common.api.PagedResponse;
import com.company.inventory.common.application.security.AuthenticatedPrincipal;
import org.springframework.data.domain.Pageable;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public interface ReturnsService {

    PagedResponse<ReturnView> listReturns(
            AuthenticatedPrincipal principal,
            UUID salesOrderId,
            String status,
            String search,
            Pageable pageable
    );

    ReturnDetailView getReturn(AuthenticatedPrincipal principal, UUID returnId);

    ReturnDetailView createReturn(
            AuthenticatedPrincipal principal,
            CreateReturnCommand command,
            String ipAddress
    );

    ReturnDetailView approveReturn(
            AuthenticatedPrincipal principal,
            UUID returnId,
            DecisionCommand command,
            String ipAddress
    );

    ReturnDetailView rejectReturn(
            AuthenticatedPrincipal principal,
            UUID returnId,
            RejectReturnCommand command,
            String ipAddress
    );

    ReturnDetailView inspectReturn(
            AuthenticatedPrincipal principal,
            UUID returnId,
            InspectReturnCommand command,
            String ipAddress
    );

    PagedResponse<RefundView> listRefunds(
            AuthenticatedPrincipal principal,
            UUID salesOrderId,
            UUID returnRequestId,
            String status,
            String search,
            Pageable pageable
    );

    RefundDetailView getRefund(AuthenticatedPrincipal principal, UUID refundId);

    RefundDetailView createRefund(
            AuthenticatedPrincipal principal,
            CreateRefundCommand command,
            String ipAddress
    );

    RefundDetailView recordRefund(
            AuthenticatedPrincipal principal,
            UUID refundId,
            RecordRefundCommand command,
            String ipAddress
    );

    record CreateReturnItemCommand(
            UUID salesOrderItemId,
            BigDecimal quantity,
            String returnCondition
    ) {
    }

    record CreateReturnCommand(
            UUID salesOrderId,
            String returnNumber,
            String returnReason,
            String notes,
            List<CreateReturnItemCommand> items
    ) {
    }

    record DecisionCommand(
            String notes
    ) {
    }

    record RejectReturnCommand(
            String reason,
            String notes
    ) {
    }

    record InspectItemCommand(
            UUID returnItemId,
            BigDecimal receivedQuantity,
            BigDecimal restockedQuantity,
            BigDecimal damagedQuantity,
            BigDecimal quarantinedQuantity,
            BigDecimal rejectedQuantity,
            String disposition,
            String inspectionNotes,
            String batchNumber,
            LocalDate manufactureDate,
            LocalDate expiryDate,
            List<String> restockedSerialNumbers,
            List<String> damagedSerialNumbers,
            List<String> quarantinedSerialNumbers
    ) {
    }

    record InspectReturnCommand(
            List<InspectItemCommand> items,
            String notes
    ) {
    }

    record InspectionView(
            UUID id,
            String inspectionStatus,
            String disposition,
            BigDecimal acceptedQuantity,
            BigDecimal damagedQuantity,
            BigDecimal quarantinedQuantity,
            BigDecimal rejectedQuantity,
            String inspectionNotes,
            UUID inspectedByUserId,
            Instant inspectedAt
    ) {
    }

    record ReturnItemView(
            UUID id,
            UUID salesOrderItemId,
            UUID productVariantId,
            UUID receivingWarehouseId,
            String skuSnapshot,
            String productNameSnapshot,
            String variantNameSnapshot,
            BigDecimal requestedQuantity,
            BigDecimal approvedQuantity,
            BigDecimal receivedQuantity,
            BigDecimal restockedQuantity,
            BigDecimal damagedQuantity,
            BigDecimal quarantinedQuantity,
            BigDecimal rejectedQuantity,
            String returnCondition,
            BigDecimal originalUnitCost,
            UUID originalCostLayerId,
            String currency,
            List<InspectionView> inspections
    ) {
    }

    record ReturnView(
            UUID id,
            UUID companyId,
            String returnNumber,
            UUID salesOrderId,
            String orderNumberSnapshot,
            UUID customerId,
            String customerNameSnapshot,
            String returnReason,
            String returnStatus,
            String currency,
            Instant requestedAt,
            UUID requestedBy,
            UUID approvedByUserId,
            Instant approvedAt,
            UUID rejectedByUserId,
            Instant rejectedAt,
            String rejectionReason,
            Instant completedAt,
            String notes,
            Instant createdAt,
            Instant updatedAt
    ) {
    }

    record ReturnDetailView(
            ReturnView returnRequest,
            List<ReturnItemView> items
    ) {
    }

    record CreateRefundItemCommand(
            UUID returnItemId,
            BigDecimal quantity,
            BigDecimal productAmount,
            BigDecimal discountAdjustment,
            BigDecimal taxAdjustment,
            BigDecimal shippingAdjustment,
            BigDecimal refundAmount
    ) {
    }

    record CreateRefundCommand(
            UUID returnRequestId,
            String refundReference,
            String currency,
            String paymentReference,
            String notes,
            List<CreateRefundItemCommand> items
    ) {
    }

    record RecordRefundCommand(
            String paymentReference,
            String notes
    ) {
    }

    record RefundItemView(
            UUID id,
            UUID returnItemId,
            BigDecimal quantity,
            BigDecimal productAmount,
            BigDecimal discountAdjustment,
            BigDecimal taxAdjustment,
            BigDecimal shippingAdjustment,
            BigDecimal refundAmount,
            String currency
    ) {
    }

    record RefundView(
            UUID id,
            UUID companyId,
            String refundReference,
            UUID returnRequestId,
            String returnNumber,
            UUID salesOrderId,
            String orderNumber,
            String currency,
            BigDecimal refundAmount,
            String refundStatus,
            String paymentReference,
            UUID approvedByUserId,
            Instant approvedAt,
            Instant settledAt,
            String notes,
            Instant createdAt,
            Instant updatedAt
    ) {
    }

    record RefundDetailView(
            RefundView refund,
            List<RefundItemView> items,
            BigDecimal orderPaidAmount,
            BigDecimal remainingRefundableAmount
    ) {
    }
}
