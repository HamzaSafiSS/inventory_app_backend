package com.company.inventory.background.infrastructure;

import com.company.inventory.background.application.BackgroundJobContext;
import com.company.inventory.background.application.BackgroundJobHandler;
import com.company.inventory.background.application.BackgroundProperties;
import com.company.inventory.common.application.idempotency.IdempotencyMaintenancePort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.Instant;

/**
 * Purges expired idempotency records older than the configured retention grace window.
 */
@Component
class IdempotencyCleanupJobHandler implements BackgroundJobHandler {

    static final String JOB_TYPE = "MAINTENANCE_IDEMPOTENCY_CLEANUP";
    private static final Logger log = LoggerFactory.getLogger(IdempotencyCleanupJobHandler.class);

    private final IdempotencyMaintenancePort idempotencyMaintenancePort;
    private final BackgroundProperties properties;

    IdempotencyCleanupJobHandler(
            IdempotencyMaintenancePort idempotencyMaintenancePort,
            BackgroundProperties properties
    ) {
        this.idempotencyMaintenancePort = idempotencyMaintenancePort;
        this.properties = properties;
    }

    @Override
    public String jobType() {
        return JOB_TYPE;
    }

    @Override
    public void execute(BackgroundJobContext context) {
        Instant cutoff = Instant.now().minus(properties.maintenance().idempotencyRetentionGrace());
        long deleted = idempotencyMaintenancePort.purgeExpiredRecords(cutoff);
        if (deleted > 0) {
            log.info("Purged {} expired idempotency record(s) before {}", deleted, cutoff);
        }
    }
}

