package com.company.inventory.notification.application;

import java.util.Map;

/**
 * Explicit routing policy from business event types to the internal permission that should receive
 * the corresponding notification. Events absent from this map only reach portal customers when the
 * payload carries a customer identifier. This module never reimplements module business rules.
 */
public final class NotificationRoutingPolicy {

    private static final Map<String, String> INTERNAL_PERMISSION_BY_EVENT = Map.ofEntries(
            Map.entry("ORDER_CONFIRMED", "ORDER_VIEW"),
            Map.entry("ORDER_CANCELLED", "ORDER_VIEW"),
            Map.entry("FULFILLMENT_PACKED", "FULFILLMENT_MANAGE"),
            Map.entry("FULFILLMENT_DISPATCHED", "FULFILLMENT_MANAGE"),
            Map.entry("DELIVERY_CREATED", "DELIVERY_VIEW"),
            Map.entry("DELIVERY_ASSIGNED", "DELIVERY_VIEW"),
            Map.entry("DELIVERY_STARTED", "DELIVERY_VIEW"),
            Map.entry("DELIVERY_STATUS_UPDATED", "DELIVERY_VIEW"),
            Map.entry("DELIVERY_FAILED", "DELIVERY_VIEW"),
            Map.entry("DELIVERY_COMPLETED", "DELIVERY_VIEW"),
            Map.entry("PAYMENT_RECORDED", "PAYMENT_VIEW"),
            Map.entry("REFUND_RECORDED", "REFUND_VIEW"),
            Map.entry("RETURN_REQUESTED", "REFUND_VIEW"),
            Map.entry("RETURN_APPROVED", "REFUND_VIEW"),
            Map.entry("RETURN_REJECTED", "REFUND_VIEW"),
            Map.entry("RETURN_INSPECTED", "REFUND_VIEW"),
            Map.entry("PROCUREMENT_PO_APPROVED", "PURCHASE_ORDER_VIEW"),
            Map.entry("PROCUREMENT_GOODS_RECEIVED", "PURCHASE_ORDER_VIEW"),
            Map.entry("INVENTORY_STOCK_ADJUSTED", "INVENTORY_VIEW")
    );

    private NotificationRoutingPolicy() {
    }

    public static String internalPermissionFor(String eventType) {
        return INTERNAL_PERMISSION_BY_EVENT.get(eventType);
    }

    public static boolean isCustomerFacing(String eventType) {
        return switch (eventType) {
            case "ORDER_CONFIRMED",
                 "ORDER_CANCELLED",
                 "DELIVERY_STARTED",
                 "DELIVERY_FAILED",
                 "DELIVERY_COMPLETED",
                 "REFUND_RECORDED",
                 "RETURN_APPROVED",
                 "RETURN_REJECTED",
                 "RETURN_INSPECTED" -> true;
            default -> false;
        };
    }
}
