package com.company.inventory.order.application;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Public application port exposed by {@code order} for the {@code delivery} module
 * to inspect dispatched orders, verify portal customer ownership, and report delivery progress
 * ({@code DELIVERED}).
 */
public interface OrderDeliveryPort {

    OrderForDeliveryView requireOrderForDelivery(UUID companyId, UUID orderId);

    Optional<OrderForDeliveryView> findOrderForPortalTracking(UUID customerAccountId, List<UUID> linkedCustomerIds, UUID orderId);

    String applyDeliveryProgress(
            UUID companyId,
            UUID orderId,
            Map<UUID, BigDecimal> deliveredByOrderItemId,
            String reason,
            UUID actorUserId,
            String actorType,
            Instant now
    );

    record OrderDeliveryItemView(
            UUID orderItemId,
            UUID productVariantId,
            UUID warehouseId,
            String skuSnapshot,
            String productNameSnapshot,
            String variantNameSnapshot,
            BigDecimal orderedQuantity,
            BigDecimal dispatchedQuantity,
            BigDecimal deliveredQuantity
    ) {
    }

    record OrderForDeliveryView(
            UUID orderId,
            UUID companyId,
            String orderNumber,
            String status,
            UUID customerId,
            UUID customerAccountId,
            String customerNameSnapshot,
            UUID deliveryAddressId,
            String deliveryAddressSnapshot,
            Instant createdAt,
            Instant confirmedAt,
            List<OrderDeliveryItemView> items
    ) {
    }
}

