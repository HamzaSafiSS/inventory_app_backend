package com.company.inventory.common.application.idempotency;

import java.time.Instant;

/**
 * Maintenance contract for cleaning up expired idempotency records via background processing.
 */
public interface IdempotencyMaintenancePort {

    long purgeExpiredRecords(Instant cutoff);
}

