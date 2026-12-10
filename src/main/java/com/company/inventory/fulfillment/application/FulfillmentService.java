package com.company.inventory.fulfillment.application;

import com.company.inventory.common.api.PagedResponse;
import com.company.inventory.common.application.security.AuthenticatedPrincipal;
import org.springframework.data.domain.Pageable;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface FulfillmentService {

    PagedResponse<FulfillmentView> listFulfillments(
            AuthenticatedPrincipal principal,
            UUID salesOrderId,
            UUID warehouseId,
            String status,
            String search,
            Pageable pageable
    );

    FulfillmentDetailView getFulfillment(AuthenticatedPrincipal principal, UUID fulfillmentId);

    OrderFulfillmentProgressView getOrderFulfillmentProgress(AuthenticatedPrincipal principal, UUID orderId);

    FulfillmentDetailView createFulfillment(
            AuthenticatedPrincipal principal,
            CreateFulfillmentCommand command,
            String ipAddress
    );

    FulfillmentDetailView startPicking(
            AuthenticatedPrincipal principal,
            UUID fulfillmentId,
            StartPickingCommand command,
            String ipAddress
    );

    FulfillmentDetailView completePicking(
            AuthenticatedPrincipal principal,
            UUID fulfillmentId,
            CompletePickingCommand command,
            String ipAddress
    );

    FulfillmentDetailView packFulfillment(
            AuthenticatedPrincipal principal,
            UUID fulfillmentId,
            PackFulfillmentCommand command,
            String ipAddress
    );

    FulfillmentDetailView prepareDispatch(
            AuthenticatedPrincipal principal,
            UUID fulfillmentId,
            PrepareDispatchCommand command,
            String ipAddress
    );

    FulfillmentDetailView dispatchFulfillment(
            AuthenticatedPrincipal principal,
            UUID fulfillmentId,
            DispatchFulfillmentCommand command,
            String ipAddress
    );

    FulfillmentDetailView failFulfillment(
            AuthenticatedPrincipal principal,
            UUID fulfillmentId,
            String reason,
            String ipAddress
    );

    FulfillmentDetailView cancelFulfillment(
            AuthenticatedPrincipal principal,
            UUID fulfillmentId,
            String reason,
            String ipAddress
    );

    record FulfillmentAllocationItemCommand(
            UUID orderItemId,
            BigDecimal quantity,
            String binLocation
    ) {
    }

    record CreateFulfillmentCommand(
            UUID salesOrderId,
            UUID warehouseId,
            String fulfillmentNumber,
            UUID assignedToUserId,
            String notes,
            List<FulfillmentAllocationItemCommand> items
    ) {
    }

    record StartPickingCommand(
            UUID assignedToUserId,
            String notes
    ) {
    }

    record CompletePickingItemCommand(
            UUID pickingTaskItemId,
            UUID orderItemId,
            BigDecimal pickedQuantity,
            BigDecimal shortageQuantity,
            UUID pickedBatchId,
            String pickedBatchNumber,
            List<String> pickedSerials,
            String discrepancyReason,
            String binLocation
    ) {
    }

    record CompletePickingCommand(
            UUID verifiedByUserId,
            String notes,
            List<CompletePickingItemCommand> items
    ) {
    }

    record PackItemCommand(
            UUID pickingTaskItemId,
            BigDecimal packedQuantity
    ) {
    }

    record PackFulfillmentCommand(
            String packageReference,
            String packageDescription,
            BigDecimal packageWeight,
            String weightUnit,
            UUID verifiedByUserId,
            Boolean completed,
            String discrepancyNotes,
            List<PackItemCommand> items
    ) {
    }

    record PrepareDispatchCommand(
            String notes
    ) {
    }

    record DispatchFulfillmentCommand(
            String dispatchNumber,
            String carrierReference,
            String notes
    ) {
    }

    record FulfillmentView(
            UUID id,
            UUID companyId,
            String fulfillmentNumber,
            UUID salesOrderId,
            String orderNumber,
            UUID warehouseId,
            String warehouseCode,
            String warehouseName,
            UUID reservationId,
            String status,
            UUID assignedToUserId,
            UUID createdByUserId,
            UUID readyForDispatchByUserId,
            Instant readyForDispatchAt,
            Instant dispatchedAt,
            Instant completedAt,
            String failureReason,
            String notes,
            Instant createdAt,
            Instant updatedAt
    ) {
    }

    record PickingTaskItemView(
            UUID id,
            UUID pickingTaskId,
            UUID orderItemId,
            UUID productVariantId,
            String skuSnapshot,
            String binLocation,
            BigDecimal requestedQuantity,
            BigDecimal pickedQuantity,
            BigDecimal packedQuantity,
            BigDecimal shortageQuantity,
            BigDecimal dispatchedQuantity,
            String pickingStatus,
            UUID pickedBatchId,
            String pickedBatchNumber,
            List<String> pickedSerials,
            String discrepancyReason,
            UUID inventoryMovementId
    ) {
    }

    record PickingTaskView(
            UUID id,
            UUID fulfillmentId,
            UUID assignedToUserId,
            String pickingStatus,
            UUID startedByUserId,
            Instant startedAt,
            UUID completedByUserId,
            Instant completedAt,
            UUID verifiedByUserId,
            Instant verifiedAt,
            String notes,
            List<PickingTaskItemView> items
    ) {
    }

    record PackingRecordView(
            UUID id,
            UUID fulfillmentId,
            String packageReference,
            String packageDescription,
            BigDecimal packageWeight,
            String weightUnit,
            String packingStatus,
            UUID packedByUserId,
            UUID verifiedByUserId,
            Instant packedAt,
            String discrepancyNotes
    ) {
    }

    record DispatchRecordView(
            UUID id,
            UUID fulfillmentId,
            String dispatchNumber,
            String dispatchStatus,
            Instant dispatchedAt,
            UUID dispatchedByUserId,
            BigDecimal totalDispatchedQuantity,
            String carrierReference,
            String notes
    ) {
    }

    record FulfillmentStatusHistoryView(
            UUID id,
            String fromStatus,
            String toStatus,
            String reason,
            UUID actorUserId,
            String actorType,
            Instant occurredAt
    ) {
    }

    record FulfillmentDetailView(
            FulfillmentView fulfillment,
            PickingTaskView pickingTask,
            List<PackingRecordView> packingRecords,
            DispatchRecordView dispatchRecord,
            List<FulfillmentStatusHistoryView> statusHistory
    ) {
    }

    record OrderItemFulfillmentProgressView(
            UUID orderItemId,
            UUID productVariantId,
            UUID warehouseId,
            String sku,
            String productName,
            String variantName,
            BigDecimal orderedQuantity,
            BigDecimal allocatedQuantity,
            BigDecimal pickedQuantity,
            BigDecimal packedQuantity,
            BigDecimal dispatchedQuantity,
            BigDecimal remainingQuantity
    ) {
    }

    record OrderFulfillmentProgressView(
            UUID orderId,
            String orderNumber,
            String orderStatus,
            UUID reservationId,
            BigDecimal totalOrderedQuantity,
            BigDecimal totalPickedQuantity,
            BigDecimal totalPackedQuantity,
            BigDecimal totalDispatchedQuantity,
            BigDecimal totalRemainingQuantity,
            List<OrderItemFulfillmentProgressView> items,
            List<FulfillmentView> fulfillments
    ) {
    }
}

