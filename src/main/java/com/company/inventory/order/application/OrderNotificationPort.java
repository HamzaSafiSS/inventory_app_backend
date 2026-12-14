package com.company.inventory.order.application;

import java.util.Optional;
import java.util.UUID;

/**
 * Read-only notification integration port exposed by the {@code order} module. Allows the
 * notification module to resolve the owning customer of an order without importing order domain or
 * infrastructure types.
 */
public interface OrderNotificationPort {

    Optional<UUID> findCustomerId(UUID companyId, UUID salesOrderId);
}
