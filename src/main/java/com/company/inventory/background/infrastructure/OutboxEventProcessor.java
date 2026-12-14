package com.company.inventory.background.infrastructure;

import com.company.inventory.background.application.BackgroundProperties;
import com.company.inventory.background.application.OutboxEventMessage;
import com.company.inventory.background.application.OutboxEventHandler;
import com.company.inventory.background.application.PermanentBackgroundJobException;
import com.company.inventory.background.application.SystemAlertPort;
import com.company.inventory.background.domain.OutboxEventStatus;
import com.company.inventory.tenant.application.CompanyManagementPort;
import com.company.inventory.tenant.application.TenantContextPort;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Claims and processes committed outbox events with at-least-once semantics. Event handlers must
 * therefore be idempotent. Unknown event types are completed as no-ops so that informational
 * events do not retry forever.
 */
@Component
public class OutboxEventProcessor {

    private static final Logger log = LoggerFactory.getLogger(OutboxEventProcessor.class);

    private final OutboxEventRepository outboxEventRepository;
    private final List<OutboxEventHandler> handlers;
    private final BackgroundProperties properties;
    private final TenantContextPort tenantContextPort;
    private final CompanyManagementPort companyManagementPort;
    private final TransactionTemplate transactionTemplate;
    private final ObjectProvider<SystemAlertPort> systemAlertPortProvider;
    private final Counter processedCounter;
    private final Counter failedCounter;
    private final String workerId = "outbox-" + UUID.randomUUID().toString().substring(0, 8);

    OutboxEventProcessor(
            OutboxEventRepository outboxEventRepository,
            List<OutboxEventHandler> handlers,
            BackgroundProperties properties,
            TenantContextPort tenantContextPort,
            CompanyManagementPort companyManagementPort,
            TransactionTemplate transactionTemplate,
            ObjectProvider<SystemAlertPort> systemAlertPortProvider,
            MeterRegistry meterRegistry
    ) {
        this.outboxEventRepository = outboxEventRepository;
        this.handlers = List.copyOf(handlers);
        this.properties = properties;
        this.tenantContextPort = tenantContextPort;
        this.companyManagementPort = companyManagementPort;
        this.transactionTemplate = transactionTemplate;
        this.systemAlertPortProvider = systemAlertPortProvider;
        this.processedCounter = meterRegistry.counter("inventory.background.outbox.processed");
        this.failedCounter = meterRegistry.counter("inventory.background.outbox.failed");
    }

    @Scheduled(
            fixedDelayString = "${app.background.outbox.fixed-delay:5s}",
            initialDelayString = "${app.background.outbox.initial-delay:5s}"
    )
    public void scheduledRun() {
        if (!properties.schedulingEnabled() || !properties.outbox().enabled()) {
            return;
        }
        try {
            int processed = processPendingEvents();
            if (processed > 0) {
                log.debug("Outbox worker {} processed {} event(s)", workerId, processed);
            }
        } catch (RuntimeException ex) {
            log.error("Outbox polling cycle failed", ex);
        }
    }

    /**
     * Processes one polling cycle synchronously. Exposed for operational tooling and integration tests.
     */
    public int processPendingEvents() {
        BackgroundProperties.WorkerProperties config = properties.outbox();
        Instant now = Instant.now();
        transactionTemplate.executeWithoutResult(status -> {
            tenantContextPort.applyTransactionRlsScope("PLATFORM_ADMIN");
            List<UUID> recoveredIds = outboxEventRepository.recoverStaleEvents(
                    now.minus(config.staleTimeout()), now, config.maxAttempts());
            if (recoveredIds != null && !recoveredIds.isEmpty()) {
                handleRecoveredStaleEvents(recoveredIds);
            }
        });
        List<UUID> claimed = transactionTemplate.execute(status ->
                outboxEventRepository.claimDueEvents(Instant.now(), workerId, config.batchSize()));
        if (claimed == null || claimed.isEmpty()) {
            return 0;
        }
        int processed = 0;
        for (UUID eventId : claimed) {
            if (processEvent(eventId)) {
                processed++;
            }
        }
        return processed;
    }

    private boolean processEvent(UUID eventId) {
        try {
            transactionTemplate.executeWithoutResult(status -> executeEvent(eventId));
            processedCounter.increment();
            return true;
        } catch (RuntimeException ex) {
            failedCounter.increment();
            handleFailure(eventId, ex);
            return false;
        }
    }

    private void executeEvent(UUID eventId) {
        OutboxEventEntity event = outboxEventRepository.findById(eventId).orElse(null);
        if (event == null || event.getStatus() != OutboxEventStatus.PROCESSING) {
            return;
        }
        if (event.getCompanyId() != null) {
            tenantContextPort.applyTransactionRlsScope("BACKGROUND_WORKER");
            tenantContextPort.applyTransactionTenantContext(event.getCompanyId());
            companyManagementPort.requireActiveCompany(event.getCompanyId());
        } else {
            tenantContextPort.applyTransactionRlsScope("PLATFORM_ADMIN");
        }
        OutboxEventMessage message = new OutboxEventMessage(
                event.getId(),
                event.getCompanyId(),
                event.getAggregateType(),
                event.getAggregateId(),
                event.getEventType(),
                event.getPayload(),
                event.getCorrelationId()
        );
        boolean handled = false;
        for (OutboxEventHandler handler : handlers) {
            if (handler.supports(event.getEventType())) {
                handler.handle(message);
                handled = true;
            }
        }
        if (!handled) {
            log.debug("No handler registered for outbox event type {}; completing as no-op",
                    event.getEventType());
        }
        event.markProcessed(Instant.now());
        outboxEventRepository.save(event);
    }

    private void handleFailure(UUID eventId, RuntimeException error) {
        Instant attemptFinishedAt = Instant.now();
        transactionTemplate.executeWithoutResult(status -> {
            OutboxEventEntity event = outboxEventRepository.findById(eventId).orElse(null);
            if (event == null) {
                return;
            }
            if (event.getCompanyId() != null) {
                tenantContextPort.applyTransactionRlsScope("BACKGROUND_WORKER");
                tenantContextPort.applyTransactionTenantContext(event.getCompanyId());
            } else {
                tenantContextPort.applyTransactionRlsScope("PLATFORM_ADMIN");
            }
            int attempt = Math.max(1, event.getAttemptCount());
            BackgroundProperties.WorkerProperties config = properties.outbox();
            boolean permanent = error instanceof PermanentBackgroundJobException;
            boolean exhausted = permanent || attempt >= config.maxAttempts();
            String safeError = BackgroundJobWorker.safeError(error);
            Instant now = Instant.now();
            Instant nextAttemptAt = exhausted
                    ? now
                    : now.plus(backoff(attempt, config));
            event.recordFailure(safeError, exhausted, nextAttemptAt, now);
            outboxEventRepository.save(event);
            if (exhausted && event.getCompanyId() != null) {
                raiseOutboxAlert(event.getCompanyId(), event.getEventType(), event.getId(), safeError);
            }
            log.warn("Outbox event {} attempt {} failed (exhausted={}, finishedAt={}): {}",
                    event.getId(), attempt, exhausted, attemptFinishedAt, safeError);
        });
    }

    private void handleRecoveredStaleEvents(List<UUID> recoveredIds) {
        List<OutboxEventEntity> recovered = outboxEventRepository.findAllById(recoveredIds);
        for (OutboxEventEntity event : recovered) {
            if (event.getStatus() != OutboxEventStatus.FAILED || event.getCompanyId() == null) {
                continue;
            }
            tenantContextPort.applyTransactionRlsScope("BACKGROUND_WORKER");
            tenantContextPort.applyTransactionTenantContext(event.getCompanyId());
            String safeError = event.getLastError() != null
                    ? event.getLastError()
                    : "Worker lock expired before completion";
            raiseOutboxAlert(event.getCompanyId(), event.getEventType(), event.getId(), safeError);
            tenantContextPort.applyTransactionRlsScope("PLATFORM_ADMIN");
        }
    }

    private void raiseOutboxAlert(UUID companyId, String eventType, UUID eventId, String safeError) {
        SystemAlertPort alerts = systemAlertPortProvider.getIfAvailable();
        if (alerts == null) {
            return;
        }
        try {
            alerts.alertJobFailure(companyId, "OUTBOX_" + eventType, eventId, safeError);
        } catch (RuntimeException alertError) {
            log.warn("Failed to raise outbox alert for event {}: {}",
                    eventId, BackgroundJobWorker.safeError(alertError));
        }
    }

    private Duration backoff(int attempt, BackgroundProperties.WorkerProperties config) {
        double multiplier = Math.pow(config.multiplier(), Math.max(0, attempt - 1));
        long millis = (long) (config.initialDelay().toMillis() * multiplier);
        long capped = Math.min(millis, config.maxDelay().toMillis());
        return Duration.ofMillis(Math.max(1, capped));
    }

    public String workerId() {
        return workerId;
    }

    public boolean hasHandlerFor(String eventType) {
        return handlers.stream().anyMatch(handler -> handler.supports(eventType));
    }
}
