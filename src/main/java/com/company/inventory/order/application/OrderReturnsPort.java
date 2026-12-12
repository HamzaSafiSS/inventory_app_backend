package com.company.inventory.order.application;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Public application port exposed by {@code order} for the {@code returns} module to read the
 * original sale, validate returnable dispatched quantities, and record physically returned
 * quantities without crossing module boundaries.
 */
public interface OrderReturnsPort {

    OrderForReturnView requireOrderForReturn(UUID companyId, UUID orderId);

    void applyReturnProgress(
            UUID companyId,
            UUID orderId,
            Map<UUID, BigDecimal> returnedByOrderItemId,
            String reason,
            UUID actorUserId,
            String actorType,
            Instant now
    );

    record OrderReturnItemView(
            UUID orderItemId,
            UUID productVariantId,
            UUID warehouseId,
            String skuSnapshot,
            String productNameSnapshot,
            String variantNameSnapshot,
            BigDecimal orderedQuantity,
            BigDecimal dispatchedQuantity,
            BigDecimal deliveredQuantity,
            BigDecimal returnedQuantity,
            BigDecimal unitPrice,
            BigDecimal lineNetAmount
    ) {
        public BigDecimal remainingReturnableQuantity() {
            return dispatchedQuantity.subtract(returnedQuantity);
        }
    }

    record OrderForReturnView(
            UUID orderId,
            UUID companyId,
            String orderNumber,
            String status,
            UUID customerId,
            String customerNameSnapshot,
            String currency,
            List<OrderReturnItemView> items
    ) {
    }
}
