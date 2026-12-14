package com.company.inventory.background.infrastructure;

import com.company.inventory.background.application.BackgroundJobContext;
import com.company.inventory.background.application.BackgroundJobHandler;
import com.company.inventory.background.application.BackgroundProperties;
import com.company.inventory.background.application.PermanentBackgroundJobException;
import com.company.inventory.background.application.SystemAlertPort;
import com.company.inventory.background.domain.BackgroundJobExecutionOutcome;
import com.company.inventory.background.domain.BackgroundJobStatus;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Claims and executes due background jobs. Claiming uses {@code FOR UPDATE SKIP LOCKED} so that
 * multiple application instances never execute the same attempt concurrently, while abandoned
 * {@code PROCESSING} jobs are recovered after a configurable stale timeout.
 */
@Component
public class BackgroundJobWorker {

    private static final Logger log = LoggerFactory.getLogger(BackgroundJobWorker.class);

    private final BackgroundJobRepository jobRepository;
    private final BackgroundJobExecutionRepository executionRepository;
    private final Map<String, BackgroundJobHandler> handlersByType;
    private final BackgroundProperties properties;
    private final TenantContextPort tenantContextPort;
    private final CompanyManagementPort companyManagementPort;
    private final TransactionTemplate transactionTemplate;
    private final ObjectProvider<SystemAlertPort> systemAlertPortProvider;
    private final Counter completedCounter;
    private final Counter failedCounter;
    private final String workerId = "worker-" + UUID.randomUUID().toString().substring(0, 8);

    BackgroundJobWorker(
            BackgroundJobRepository jobRepository,
            BackgroundJobExecutionRepository executionRepository,
            List<BackgroundJobHandler> handlers,
            BackgroundProperties properties,
            TenantContextPort tenantContextPort,
            CompanyManagementPort companyManagementPort,
            TransactionTemplate transactionTemplate,
            ObjectProvider<SystemAlertPort> systemAlertPortProvider,
            MeterRegistry meterRegistry
    ) {
        this.jobRepository = jobRepository;
        this.executionRepository = executionRepository;
        this.handlersByType = indexHandlers(handlers);
        this.properties = properties;
        this.tenantContextPort = tenantContextPort;
        this.companyManagementPort = companyManagementPort;
        this.transactionTemplate = transactionTemplate;
        this.systemAlertPortProvider = systemAlertPortProvider;
        this.completedCounter = meterRegistry.counter("inventory.background.jobs.completed");
        this.failedCounter = meterRegistry.counter("inventory.background.jobs.failed");
    }

    @Scheduled(
            fixedDelayString = "${app.background.jobs.fixed-delay:5s}",
            initialDelayString = "${app.background.jobs.initial-delay:5s}"
    )
    public void scheduledRun() {
        if (!properties.schedulingEnabled() || !properties.jobs().enabled()) {
            return;
        }
        try {
            int processed = processDueJobs();
            if (processed > 0) {
                log.debug("Background worker {} processed {} job(s)", workerId, processed);
            }
        } catch (RuntimeException ex) {
            log.error("Background job polling cycle failed", ex);
        }
    }

    /**
     * Processes one polling cycle synchronously. Exposed for operational tooling and integration tests.
     */
    public int processDueJobs() {
        BackgroundProperties.WorkerProperties config = properties.jobs();
        Instant now = Instant.now();
        transactionTemplate.executeWithoutResult(status -> {
            tenantContextPort.applyTransactionRlsScope("PLATFORM_ADMIN");
            List<UUID> recoveredIds = jobRepository.recoverStaleJobs(now.minus(config.staleTimeout()), now);
            if (recoveredIds != null && !recoveredIds.isEmpty()) {
                handleRecoveredStaleJobs(recoveredIds, now);
            }
        });
        List<UUID> claimed = transactionTemplate.execute(status -> {
            tenantContextPort.applyTransactionRlsScope("PLATFORM_ADMIN");
            return jobRepository.claimDueJobs(Instant.now(), workerId, config.batchSize());
        });
        if (claimed == null || claimed.isEmpty()) {
            return 0;
        }
        int processed = 0;
        for (UUID jobId : claimed) {
            processJob(jobId);
            processed++;
        }
        return processed;
    }

    private void processJob(UUID jobId) {
        Instant attemptStartedAt = Instant.now();
        BackgroundJobContext context;
        try {
            context = transactionTemplate.execute(status -> executeAttempt(jobId, attemptStartedAt));
        } catch (JobExecutionFailure failure) {
            handleFailure(jobId, attemptStartedAt, failure.getCause() != null ? failure.getCause() : failure);
            return;
        } catch (RuntimeException unexpected) {
            handleFailure(jobId, attemptStartedAt, unexpected);
            return;
        }
        if (context == null) {
            return;
        }
        completedCounter.increment();
    }

    private BackgroundJobContext executeAttempt(UUID jobId, Instant attemptStartedAt) {
        tenantContextPort.applyTransactionRlsScope("PLATFORM_ADMIN");
        BackgroundJobEntity job = jobRepository.findById(jobId).orElse(null);
        if (job == null || job.getStatus() != com.company.inventory.background.domain.BackgroundJobStatus.PROCESSING) {
            return null;
        }
        applyJobContext(job.getCompanyId());
        requireActiveCompany(job.getCompanyId());
        BackgroundJobContext context = new BackgroundJobContext(
                job.getId(),
                job.getCompanyId(),
                job.getJobType(),
                job.getPayload(),
                job.getAttemptCount(),
                job.getMaxAttempts(),
                workerId
        );
        BackgroundJobHandler handler = handlersByType.get(job.getJobType());
        if (handler == null) {
            throw new JobExecutionFailure(
                    "No background job handler registered for type " + job.getJobType(),
                    new PermanentBackgroundJobException("No handler registered for job type " + job.getJobType())
            );
        }
        try {
            handler.execute(context);
        } catch (RuntimeException ex) {
            throw new JobExecutionFailure("Background job execution failed", ex);
        }
        Instant finishedAt = Instant.now();
        job.complete(finishedAt);
        jobRepository.save(job);
        executionRepository.save(new BackgroundJobExecutionEntity(
                job.getCompanyId(),
                job.getId(),
                job.getAttemptCount(),
                BackgroundJobExecutionOutcome.SUCCESS,
                null,
                workerId,
                attemptStartedAt,
                finishedAt
        ));
        return context;
    }

    private void handleFailure(UUID jobId, Instant attemptStartedAt, Throwable error) {
        failedCounter.increment();
        transactionTemplate.executeWithoutResult(status -> {
            tenantContextPort.applyTransactionRlsScope("PLATFORM_ADMIN");
            BackgroundJobEntity job = jobRepository.findById(jobId).orElse(null);
            if (job == null) {
                return;
            }
            applyJobContext(job.getCompanyId());
            int attempt = Math.max(1, job.getAttemptCount());
            boolean permanent = error instanceof PermanentBackgroundJobException;
            boolean exhausted = permanent || attempt >= job.getMaxAttempts();
            Instant now = Instant.now();
            Instant nextAttemptAt = exhausted ? now : now.plus(backoff(attempt));
            String safeError = safeError(error);
            job.recordFailure(safeError, exhausted, nextAttemptAt, now);
            jobRepository.save(job);
            if (!executionRepository.existsByJobIdAndAttemptNumber(jobId, attempt)) {
                executionRepository.save(new BackgroundJobExecutionEntity(
                        job.getCompanyId(),
                        jobId,
                        attempt,
                        BackgroundJobExecutionOutcome.FAILED,
                        safeError,
                        workerId,
                        attemptStartedAt,
                        now
                ));
            }
            BackgroundJobContext context = new BackgroundJobContext(
                    job.getId(), job.getCompanyId(), job.getJobType(), job.getPayload(),
                    attempt, job.getMaxAttempts(), workerId
            );
            BackgroundJobHandler handler = handlersByType.get(job.getJobType());
            if (handler != null) {
                try {
                    handler.onAttemptFailure(context, error, exhausted);
                } catch (RuntimeException callbackError) {
                    log.warn("Background job failure callback failed for job {}: {}",
                            job.getId(), safeError(callbackError));
                }
            }
            if (exhausted) {
                raiseFailureAlert(job.getCompanyId(), job.getJobType(), job.getId(), safeError);
            }
            log.warn("Background job {} attempt {} failed (exhausted={}): {}",
                    job.getId(), attempt, exhausted, safeError);
        });
    }

    private void handleRecoveredStaleJobs(List<UUID> recoveredIds, Instant now) {
        List<BackgroundJobEntity> recovered = jobRepository.findAllById(recoveredIds);
        for (BackgroundJobEntity job : recovered) {
            if (job.getStatus() != BackgroundJobStatus.FAILED) {
                continue;
            }
            applyJobContext(job.getCompanyId());
            int attempt = Math.max(1, job.getAttemptCount());
            String safeError = job.getLastError() != null
                    ? job.getLastError()
                    : "Worker lock expired before completion";
            if (!executionRepository.existsByJobIdAndAttemptNumber(job.getId(), attempt)) {
                Instant startedAt = job.getStartedAt() != null ? job.getStartedAt() : now;
                executionRepository.save(new BackgroundJobExecutionEntity(
                        job.getCompanyId(),
                        job.getId(),
                        attempt,
                        BackgroundJobExecutionOutcome.FAILED,
                        safeError,
                        workerId,
                        startedAt,
                        now
                ));
            }
            BackgroundJobContext context = new BackgroundJobContext(
                    job.getId(), job.getCompanyId(), job.getJobType(), job.getPayload(),
                    attempt, job.getMaxAttempts(), workerId
            );
            BackgroundJobHandler handler = handlersByType.get(job.getJobType());
            if (handler != null) {
                try {
                    handler.onAttemptFailure(context, new IllegalStateException(safeError), true);
                } catch (RuntimeException callbackError) {
                    log.warn("Recovered job failure callback failed for job {}: {}",
                            job.getId(), safeError(callbackError));
                }
            }
            raiseFailureAlert(job.getCompanyId(), job.getJobType(), job.getId(), safeError);
            tenantContextPort.applyTransactionRlsScope("PLATFORM_ADMIN");
        }
    }

    private void raiseFailureAlert(UUID companyId, String jobType, UUID jobId, String safeError) {
        if (companyId == null) {
            return;
        }
        SystemAlertPort alerts = systemAlertPortProvider.getIfAvailable();
        if (alerts == null) {
            return;
        }
        try {
            alerts.alertJobFailure(companyId, jobType, jobId, safeError);
        } catch (RuntimeException alertError) {
            log.warn("Failed to raise system alert for job {}: {}", jobId, safeError(alertError));
        }
    }

    private void applyJobContext(UUID companyId) {
        if (companyId == null) {
            tenantContextPort.applyTransactionRlsScope("PLATFORM_ADMIN");
        } else {
            tenantContextPort.applyTransactionRlsScope("BACKGROUND_WORKER");
            tenantContextPort.applyTransactionTenantContext(companyId);
        }
    }

    private void requireActiveCompany(UUID companyId) {
        if (companyId != null) {
            companyManagementPort.requireActiveCompany(companyId);
        }
    }

    private Duration backoff(int attempt) {
        BackgroundProperties.WorkerProperties config = properties.jobs();
        double multiplier = Math.pow(config.multiplier(), Math.max(0, attempt - 1));
        long millis = (long) (config.initialDelay().toMillis() * multiplier);
        long capped = Math.min(millis, config.maxDelay().toMillis());
        return Duration.ofMillis(Math.max(1, capped));
    }

    static String safeError(Throwable error) {
        if (error == null) {
            return "Unknown background job failure";
        }
        String message = error.getMessage();
        String type = error.getClass().getSimpleName();
        String combined = message == null || message.isBlank() ? type : type + ": " + message;
        return combined.length() <= 1000 ? combined : combined.substring(0, 1000);
    }

    private static Map<String, BackgroundJobHandler> indexHandlers(List<BackgroundJobHandler> handlers) {
        Map<String, BackgroundJobHandler> indexed = new LinkedHashMap<>();
        for (BackgroundJobHandler handler : handlers) {
            BackgroundJobHandler previous = indexed.putIfAbsent(handler.jobType(), handler);
            if (previous != null) {
                throw new IllegalStateException(
                        "Duplicate background job handler for type " + handler.jobType());
            }
        }
        return Map.copyOf(indexed);
    }

    public String workerId() {
        return workerId;
    }

    public Optional<Long> outstandingJobCount() {
        return Optional.of(jobRepository.countOutstanding());
    }
}
