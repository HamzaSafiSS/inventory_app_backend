package com.company.inventory.fulfillment.application;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Public application port exposed by {@code fulfillment} for the {@code delivery} module
 * to verify dispatched fulfillment eligibility and inspect dispatched item quantities.
 */
public interface FulfillmentDeliveryPort {

    FulfillmentDispatchView requireDispatchedFulfillment(UUID companyId, UUID fulfillmentId);

    List<FulfillmentDispatchView> listDispatchedFulfillmentsForOrder(UUID companyId, UUID salesOrderId);

    record DispatchedItemView(
            UUID pickingTaskItemId,
            UUID orderItemId,
            UUID productVariantId,
            String skuSnapshot,
            BigDecimal dispatchedQuantity
    ) {
    }

    record FulfillmentDispatchView(
            UUID fulfillmentId,
            UUID companyId,
            String fulfillmentNumber,
            UUID salesOrderId,
            UUID warehouseId,
            String status,
            Instant dispatchedAt,
            UUID dispatchRecordId,
            String dispatchNumber,
            BigDecimal totalDispatchedQuantity,
            String carrierReference,
            List<DispatchedItemView> items
    ) {
    }
}

