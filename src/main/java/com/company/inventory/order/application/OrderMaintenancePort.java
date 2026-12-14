package com.company.inventory.order.application;

import java.util.UUID;

/**
 * Background maintenance contract exposed by the {@code order} module for expiring stale timed
 * order reservations within a validated company context.
 */
public interface OrderMaintenancePort {

    int expireStaleOnlineOrdersForCompany(UUID companyId, UUID actorUserId, String actorType);
}

