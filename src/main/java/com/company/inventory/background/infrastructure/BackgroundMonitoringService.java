package com.company.inventory.background.infrastructure;

import com.company.inventory.background.application.BackgroundProperties;
import com.company.inventory.background.application.SystemAlertPort;
import com.company.inventory.background.domain.BackgroundJobStatus;
import com.company.inventory.background.domain.OutboxEventStatus;
import com.company.inventory.notification.application.NotificationOperations;
import com.company.inventory.tenant.application.TenantContextPort;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Publishes Micrometer operational gauges and evaluates backlog, delay, stuck-processing, and
 * repeated notification-failure alert conditions without exposing sensitive payloads or PII.
 */
@Component
public class BackgroundMonitoringService {

    private static final Logger log = LoggerFactory.getLogger(BackgroundMonitoringService.class);
    private static final List<BackgroundJobStatus> OUTSTANDING_JOB_STATUSES = List.of(
            BackgroundJobStatus.PENDING,
            BackgroundJobStatus.SCHEDULED,
            BackgroundJobStatus.RETRY_PENDING
    );

    private final BackgroundJobRepository jobRepository;
    private final OutboxEventRepository outboxEventRepository;
    private final BackgroundProperties properties;
    private final TenantContextPort tenantContextPort;
    private final TransactionTemplate transactionTemplate;
    private final ObjectProvider<SystemAlertPort> systemAlertPortProvider;
    private final ObjectProvider<NotificationOperations> notificationOperationsProvider;
    private final Counter alertsCounter;
    private final AtomicReference<MetricsSnapshot> latestSnapshot =
            new AtomicReference<>(new MetricsSnapshot(0, 0, 0, 0, 0, 0));

    BackgroundMonitoringService(
            BackgroundJobRepository jobRepository,
            OutboxEventRepository outboxEventRepository,
            BackgroundProperties properties,
            TenantContextPort tenantContextPort,
            TransactionTemplate transactionTemplate,
            ObjectProvider<SystemAlertPort> systemAlertPortProvider,
            ObjectProvider<NotificationOperations> notificationOperationsProvider,
            MeterRegistry meterRegistry
    ) {
        this.jobRepository = jobRepository;
        this.outboxEventRepository = outboxEventRepository;
        this.properties = properties;
        this.tenantContextPort = tenantContextPort;
        this.transactionTemplate = transactionTemplate;
        this.systemAlertPortProvider = systemAlertPortProvider;
        this.notificationOperationsProvider = notificationOperationsProvider;
        this.alertsCounter = meterRegistry.counter("inventory.background.alerts.raised");

        Gauge.builder("inventory.background.jobs.queue.pending", latestSnapshot, s -> s.get().pendingJobs())
                .register(meterRegistry);
        Gauge.builder("inventory.background.jobs.queue.processing", latestSnapshot, s -> s.get().processingJobs())
                .register(meterRegistry);
        Gauge.builder("inventory.background.jobs.queue.failed", latestSnapshot, s -> s.get().failedJobs())
                .register(meterRegistry);
        Gauge.builder("inventory.background.jobs.oldest_pending_age_seconds",
                        latestSnapshot, s -> s.get().oldestPendingJobAgeSeconds())
                .register(meterRegistry);
        Gauge.builder("inventory.background.outbox.queue.pending", latestSnapshot, s -> s.get().pendingOutboxEvents())
                .register(meterRegistry);
        Gauge.builder("inventory.background.outbox.oldest_pending_age_seconds",
                        latestSnapshot, s -> s.get().oldestPendingOutboxAgeSeconds())
                .register(meterRegistry);
    }

    @Scheduled(
            fixedDelayString = "${app.background.monitoring.fixed-delay:1m}",
            initialDelayString = "30s"
    )
    public void scheduledEvaluation() {
        if (!properties.schedulingEnabled() || !properties.monitoring().enabled()) {
            return;
        }
        try {
            evaluateOperationalHealth();
        } catch (RuntimeException ex) {
            log.error("Background monitoring cycle failed", ex);
        }
    }

    /**
     * Refreshes platform gauges and evaluates operational alert thresholds. Exposed for
     * verification in integration tests.
     */
    public int evaluateOperationalHealth() {
        Instant now = Instant.now();
        BackgroundProperties.MonitoringProperties monitoring = properties.monitoring();

        MetricsSnapshot snapshot = transactionTemplate.execute(status -> {
            tenantContextPort.applyTransactionRlsScope("PLATFORM_ADMIN");
            long pendingJobs = jobRepository.countByStatus(BackgroundJobStatus.PENDING)
                    + jobRepository.countByStatus(BackgroundJobStatus.SCHEDULED)
                    + jobRepository.countByStatus(BackgroundJobStatus.RETRY_PENDING);
            long processingJobs = jobRepository.countByStatus(BackgroundJobStatus.PROCESSING);
            long failedJobs = jobRepository.countByStatus(BackgroundJobStatus.FAILED);
            Instant oldestJobAt = jobRepository.findOldestPendingScheduledAt();
            long pendingOutbox = outboxEventRepository.countByStatus(OutboxEventStatus.PENDING);
            Instant oldestOutboxAt = outboxEventRepository.findOldestPendingCreatedAt();
            return new MetricsSnapshot(
                    pendingJobs,
                    processingJobs,
                    failedJobs,
                    ageSeconds(oldestJobAt, now),
                    pendingOutbox,
                    ageSeconds(oldestOutboxAt, now)
            );
        });
        if (snapshot != null) {
            latestSnapshot.set(snapshot);
        }

        int alertsRaised = 0;
        long cooldownSeconds = Math.max(60L, monitoring.alertCooldown().toSeconds());
        long bucket = now.getEpochSecond() / cooldownSeconds;

        Set<UUID> companyIds = transactionTemplate.execute(status -> {
            tenantContextPort.applyTransactionRlsScope("PLATFORM_ADMIN");
            Set<UUID> ids = new LinkedHashSet<>();
            ids.addAll(jobRepository.findDistinctCompanyIdsByStatusIn(
                    List.of(BackgroundJobStatus.PENDING, BackgroundJobStatus.SCHEDULED,
                            BackgroundJobStatus.RETRY_PENDING, BackgroundJobStatus.PROCESSING)));
            ids.addAll(outboxEventRepository.findDistinctCompanyIdsByStatus(OutboxEventStatus.PENDING));
            ids.addAll(outboxEventRepository.findDistinctCompanyIdsByStatus(OutboxEventStatus.PROCESSING));
            return ids;
        });

        if (companyIds != null) {
            for (UUID companyId : companyIds) {
                alertsRaised += evaluateCompanyConditions(companyId, now, bucket, monitoring);
            }
        }

        NotificationOperations notifications = notificationOperationsProvider.getIfAvailable();
        if (notifications != null) {
            Instant lookbackSince = now.minus(monitoring.notificationFailureLookback());
            Map<UUID, Long> failuresByCompany = notifications.countRecentDeliveryFailuresByCompany(lookbackSince);
            for (Map.Entry<UUID, Long> entry : failuresByCompany.entrySet()) {
                if (entry.getValue() >= monitoring.repeatedNotificationFailureThreshold()) {
                    raiseAlert(
                            entry.getKey(),
                            "REPEATED_NOTIFICATION_FAILURES",
                            entry.getValue() + " notification delivery failures occurred in the recent lookback window",
                            "ALERT:REPEATED_NOTIFICATION_FAILURES:" + entry.getKey() + ":" + bucket
                    );
                    alertsRaised++;
                }
            }
        }
        return alertsRaised;
    }

    private int evaluateCompanyConditions(
            UUID companyId,
            Instant now,
            long bucket,
            BackgroundProperties.MonitoringProperties monitoring
    ) {
        CompanyHealth companyHealth = transactionTemplate.execute(status -> {
            tenantContextPort.applyTransactionRlsScope("BACKGROUND_WORKER");
            tenantContextPort.applyTransactionTenantContext(companyId);
            long pendingJobs = jobRepository.countByCompanyIdAndStatus(companyId, BackgroundJobStatus.PENDING)
                    + jobRepository.countByCompanyIdAndStatus(companyId, BackgroundJobStatus.SCHEDULED)
                    + jobRepository.countByCompanyIdAndStatus(companyId, BackgroundJobStatus.RETRY_PENDING);
            long longRunningJobs = jobRepository.countLongRunningProcessingByCompanyId(
                    companyId, now.minus(monitoring.longRunningJobThreshold()));
            Instant oldestOutboxAt = outboxEventRepository.findOldestPendingCreatedAtByCompanyId(companyId);
            long stuckOutbox = outboxEventRepository.countStuckProcessingByCompanyId(
                    companyId, now.minus(properties.outbox().staleTimeout()));
            return new CompanyHealth(
                    pendingJobs,
                    longRunningJobs,
                    ageSeconds(oldestOutboxAt, now),
                    stuckOutbox
            );
        });
        if (companyHealth == null) {
            return 0;
        }
        int raised = 0;
        if (companyHealth.pendingJobs() >= monitoring.jobBacklogThreshold()) {
            raiseAlert(
                    companyId,
                    "JOB_BACKLOG_GROWING",
                    companyHealth.pendingJobs() + " background jobs are pending execution",
                    "ALERT:JOB_BACKLOG_GROWING:" + companyId + ":" + bucket
            );
            raised++;
        }
        if (companyHealth.longRunningJobs() > 0) {
            raiseAlert(
                    companyId,
                    "LONG_RUNNING_JOBS",
                    companyHealth.longRunningJobs() + " background job(s) exceeded expected processing duration",
                    "ALERT:LONG_RUNNING_JOBS:" + companyId + ":" + bucket
            );
            raised++;
        }
        if (companyHealth.outboxDelaySeconds() >= monitoring.outboxDelayThreshold().toSeconds()
                || companyHealth.stuckOutbox() > 0) {
            raiseAlert(
                    companyId,
                    "OUTBOX_DELAY_OR_STUCK",
                    "Outbox delay is " + companyHealth.outboxDelaySeconds()
                            + "s with " + companyHealth.stuckOutbox() + " stuck processing event(s)",
                    "ALERT:OUTBOX_DELAY_OR_STUCK:" + companyId + ":" + bucket
            );
            raised++;
        }
        return raised;
    }

    private void raiseAlert(UUID companyId, String alertType, String summary, String dedupKey) {
        alertsCounter.increment();
        log.warn("Operational alert [{}] for company {}: {}", alertType, companyId, summary);
        SystemAlertPort alertPort = systemAlertPortProvider.getIfAvailable();
        if (alertPort == null) {
            return;
        }
        try {
            transactionTemplate.executeWithoutResult(status -> {
                tenantContextPort.applyTransactionRlsScope("BACKGROUND_WORKER");
                tenantContextPort.applyTransactionTenantContext(companyId);
                alertPort.alertOperationalCondition(companyId, alertType, summary, dedupKey);
            });
        } catch (RuntimeException ex) {
            log.warn("Failed to persist operational alert {} for company {}: {}",
                    alertType, companyId, BackgroundJobWorker.safeError(ex));
        }
    }

    private static long ageSeconds(Instant timestamp, Instant now) {
        if (timestamp == null || timestamp.isAfter(now)) {
            return 0L;
        }
        return Duration.between(timestamp, now).toSeconds();
    }

    private record MetricsSnapshot(
            long pendingJobs,
            long processingJobs,
            long failedJobs,
            long oldestPendingJobAgeSeconds,
            long pendingOutboxEvents,
            long oldestPendingOutboxAgeSeconds
    ) {
    }

    private record CompanyHealth(
            long pendingJobs,
            long longRunningJobs,
            long outboxDelaySeconds,
            long stuckOutbox
    ) {
    }
}

