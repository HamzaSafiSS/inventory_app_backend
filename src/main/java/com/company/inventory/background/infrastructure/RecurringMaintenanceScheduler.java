package com.company.inventory.background.infrastructure;

import com.company.inventory.background.application.BackgroundJobRequest;
import com.company.inventory.background.application.BackgroundJobScheduler;
import com.company.inventory.background.application.BackgroundProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Schedules recurring platform maintenance jobs without duplicating work across multiple
 * application instances. Each scheduled tick acquires a PostgreSQL lease and enqueues a
 * time-bucketed idempotent {@link BackgroundJobEntity}.
 */
@Component
public class RecurringMaintenanceScheduler {

    private static final Logger log = LoggerFactory.getLogger(RecurringMaintenanceScheduler.class);
    private static final String LOCK_IDEMPOTENCY_CLEANUP = "RECURRING_IDEMPOTENCY_CLEANUP";
    private static final String LOCK_RESERVATION_EXPIRY = "RECURRING_RESERVATION_EXPIRY";

    private final SchedulerLockService schedulerLockService;
    private final BackgroundJobScheduler backgroundJobScheduler;
    private final BackgroundProperties properties;
    private final String coordinatorId = "scheduler-" + UUID.randomUUID().toString().substring(0, 8);

    RecurringMaintenanceScheduler(
            SchedulerLockService schedulerLockService,
            BackgroundJobScheduler backgroundJobScheduler,
            BackgroundProperties properties
    ) {
        this.schedulerLockService = schedulerLockService;
        this.backgroundJobScheduler = backgroundJobScheduler;
        this.properties = properties;
    }

    @Scheduled(
            fixedDelayString = "${app.background.maintenance.fixed-delay:5m}",
            initialDelayString = "1m"
    )
    public void scheduledTick() {
        if (!properties.schedulingEnabled() || !properties.maintenance().enabled()) {
            return;
        }
        try {
            enqueueDueMaintenanceJobs();
        } catch (RuntimeException ex) {
            log.error("Recurring maintenance tick failed", ex);
        }
    }

    /**
     * Attempts to coordinate and enqueue due recurring maintenance jobs. Returns the number of jobs
     * scheduled on this tick.
     */
    public int enqueueDueMaintenanceJobs() {
        Instant now = Instant.now();
        BackgroundProperties.MaintenanceProperties maintenance = properties.maintenance();
        int scheduled = 0;
        if (trySchedule(
                LOCK_IDEMPOTENCY_CLEANUP,
                IdempotencyCleanupJobHandler.JOB_TYPE,
                now,
                maintenance.idempotencyCleanupInterval(),
                maintenance.lockLease()
        )) {
            scheduled++;
        }
        if (trySchedule(
                LOCK_RESERVATION_EXPIRY,
                ReservationExpiryJobHandler.JOB_TYPE,
                now,
                maintenance.reservationExpiryInterval(),
                maintenance.lockLease()
        )) {
            scheduled++;
        }
        return scheduled;
    }

    private boolean trySchedule(
            String lockName,
            String jobType,
            Instant now,
            Duration interval,
            Duration lockLease
    ) {
        Duration effectiveLease = interval.compareTo(lockLease) < 0 ? interval : lockLease;
        if (!schedulerLockService.tryAcquire(lockName, coordinatorId, now, effectiveLease)) {
            return false;
        }
        long intervalSeconds = Math.max(1L, interval.toSeconds());
        long bucket = now.getEpochSecond() / intervalSeconds;
        String idempotencyKey = lockName + ":" + bucket;
        backgroundJobScheduler.enqueue(new BackgroundJobRequest(
                null,
                jobType,
                Map.of("bucket", bucket),
                0,
                now,
                idempotencyKey,
                null
        ));
        return true;
    }
}

