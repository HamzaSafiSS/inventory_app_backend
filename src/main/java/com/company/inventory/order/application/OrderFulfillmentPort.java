package com.company.inventory.order.application;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Public application port exposed by {@code order} for the {@code fulfillment} module
 * to inspect confirmed order allocations, transition fulfillment-driven order states
 * ({@code PROCESSING}, {@code PARTIALLY_DISPATCHED}, {@code DISPATCHED}), and track dispatched quantities.
 */
public interface OrderFulfillmentPort {

    OrderForFulfillmentView requireOrderForFulfillment(UUID companyId, UUID orderId);

    void markOrderProcessing(
            UUID companyId,
            UUID orderId,
            String reason,
            UUID actorUserId,
            String actorType,
            Instant now
    );

    String applyDispatchProgress(
            UUID companyId,
            UUID orderId,
            Map<UUID, BigDecimal> dispatchedByOrderItemId,
            String reason,
            UUID actorUserId,
            String actorType,
            Instant now
    );

    record OrderAllocationItemView(
            UUID orderItemId,
            UUID productVariantId,
            UUID warehouseId,
            String skuSnapshot,
            String productNameSnapshot,
            String variantNameSnapshot,
            BigDecimal orderedQuantity,
            BigDecimal dispatchedQuantity
    ) {
        public BigDecimal remainingDispatchableQuantity() {
            return orderedQuantity.subtract(dispatchedQuantity);
        }
    }

    record OrderForFulfillmentView(
            UUID orderId,
            UUID companyId,
            String orderNumber,
            String status,
            UUID reservationId,
            UUID customerId,
            String customerNameSnapshot,
            String deliveryAddressSnapshot,
            List<OrderAllocationItemView> items
    ) {
    }
}

