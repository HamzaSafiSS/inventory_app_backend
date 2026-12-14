package com.company.inventory.background.infrastructure;

import com.company.inventory.audit.application.AuditEventPublisher;
import com.company.inventory.audit.application.AuditEventRequest;
import com.company.inventory.background.application.BackgroundJobAdminService;
import com.company.inventory.background.application.BackgroundProperties;
import com.company.inventory.background.domain.BackgroundJobStatus;
import com.company.inventory.background.domain.OutboxEventStatus;
import com.company.inventory.common.api.PageableFactory;
import com.company.inventory.common.api.PagedResponse;
import com.company.inventory.common.application.security.AuthenticatedPrincipal;
import com.company.inventory.common.config.AppProperties;
import com.company.inventory.common.exception.BadRequestException;
import com.company.inventory.common.exception.ResourceNotFoundException;
import com.company.inventory.tenant.application.TenantContextPort;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Company-scoped and Super Administrator platform-wide monitoring and recovery service for
 * background jobs and outbox events. Enforces PostgreSQL RLS context on every transaction and
 * audits all Super Administrator monitoring queries.
 */
@Service
class JpaBackgroundJobAdminService implements BackgroundJobAdminService {

    private static final Map<String, String> JOB_SORT_FIELDS = new LinkedHashMap<>();
    private static final Map<String, String> OUTBOX_SORT_FIELDS = new LinkedHashMap<>();

    static {
        JOB_SORT_FIELDS.put("createdAt", "createdAt");
        JOB_SORT_FIELDS.put("scheduledAt", "scheduledAt");
        JOB_SORT_FIELDS.put("status", "status");
        JOB_SORT_FIELDS.put("jobType", "jobType");
        JOB_SORT_FIELDS.put("attemptCount", "attemptCount");
        JOB_SORT_FIELDS.put("priority", "priority");
        OUTBOX_SORT_FIELDS.put("createdAt", "createdAt");
        OUTBOX_SORT_FIELDS.put("nextAttemptAt", "nextAttemptAt");
        OUTBOX_SORT_FIELDS.put("status", "status");
        OUTBOX_SORT_FIELDS.put("eventType", "eventType");
        OUTBOX_SORT_FIELDS.put("attemptCount", "attemptCount");
    }

    private final BackgroundJobRepository jobRepository;
    private final BackgroundJobExecutionRepository executionRepository;
    private final OutboxEventRepository outboxEventRepository;
    private final AuditEventPublisher auditEventPublisher;
    private final TenantContextPort tenantContextPort;
    private final BackgroundProperties backgroundProperties;
    private final OutboxEventProcessor outboxEventProcessor;
    private final BackgroundJobWorker backgroundJobWorker;
    private final AppProperties appProperties;

    JpaBackgroundJobAdminService(
            BackgroundJobRepository jobRepository,
            BackgroundJobExecutionRepository executionRepository,
            OutboxEventRepository outboxEventRepository,
            AuditEventPublisher auditEventPublisher,
            TenantContextPort tenantContextPort,
            BackgroundProperties backgroundProperties,
            OutboxEventProcessor outboxEventProcessor,
            BackgroundJobWorker backgroundJobWorker,
            AppProperties appProperties
    ) {
        this.jobRepository = jobRepository;
        this.executionRepository = executionRepository;
        this.outboxEventRepository = outboxEventRepository;
        this.auditEventPublisher = auditEventPublisher;
        this.tenantContextPort = tenantContextPort;
        this.backgroundProperties = backgroundProperties;
        this.outboxEventProcessor = outboxEventProcessor;
        this.backgroundJobWorker = backgroundJobWorker;
        this.appProperties = appProperties;
    }

    @Override
    @Transactional(readOnly = true)
    public PagedResponse<BackgroundJobView> listJobs(
            AuthenticatedPrincipal principal,
            String status,
            String jobType,
            Integer page,
            Integer size,
            String sort
    ) {
        UUID companyId = requireCompany(principal);
        tenantContextPort.applyTransactionTenantContext(companyId);
        return queryJobs(companyId, status, jobType, page, size, sort);
    }

    @Override
    @Transactional(readOnly = true)
    public BackgroundJobDetailView getJob(AuthenticatedPrincipal principal, UUID jobId) {
        UUID companyId = requireCompany(principal);
        tenantContextPort.applyTransactionTenantContext(companyId);
        BackgroundJobEntity job = jobRepository.findByIdAndCompanyId(jobId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("BackgroundJob", jobId));
        return toDetail(job);
    }

    @Override
    @Transactional
    public BackgroundJobDetailView retryJob(
            AuthenticatedPrincipal principal,
            UUID jobId,
            String reason,
            String ipAddress
    ) {
        UUID companyId = requireCompany(principal);
        tenantContextPort.applyTransactionTenantContext(companyId);
        BackgroundJobEntity job = jobRepository.findByIdAndCompanyIdForUpdate(jobId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("BackgroundJob", jobId));
        String previousStatus = job.getStatus().name();
        job.retry(Instant.now());
        jobRepository.save(job);
        auditEventPublisher.record(AuditEventRequest.success(
                companyId,
                principal.principalId(),
                principal.actorType(),
                "BACKGROUND_JOB_RETRIED",
                "BackgroundJob",
                job.getId(),
                Map.of("status", previousStatus),
                Map.of("status", job.getStatus().name(), "reason", safeReason(reason)),
                ipAddress
        ));
        return toDetail(job);
    }

    @Override
    @Transactional
    public BackgroundJobDetailView cancelJob(
            AuthenticatedPrincipal principal,
            UUID jobId,
            String reason,
            String ipAddress
    ) {
        UUID companyId = requireCompany(principal);
        tenantContextPort.applyTransactionTenantContext(companyId);
        BackgroundJobEntity job = jobRepository.findByIdAndCompanyIdForUpdate(jobId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("BackgroundJob", jobId));
        String previousStatus = job.getStatus().name();
        job.cancel(Instant.now());
        jobRepository.save(job);
        auditEventPublisher.record(AuditEventRequest.success(
                companyId,
                principal.principalId(),
                principal.actorType(),
                "BACKGROUND_JOB_CANCELLED",
                "BackgroundJob",
                job.getId(),
                Map.of("status", previousStatus),
                Map.of("status", job.getStatus().name(), "reason", safeReason(reason)),
                ipAddress
        ));
        return toDetail(job);
    }

    @Override
    @Transactional(readOnly = true)
    public PagedResponse<OutboxEventView> listOutboxEvents(
            AuthenticatedPrincipal principal,
            String status,
            String eventType,
            Integer page,
            Integer size,
            String sort
    ) {
        UUID companyId = requireCompany(principal);
        tenantContextPort.applyTransactionTenantContext(companyId);
        return queryOutboxEvents(companyId, status, eventType, page, size, sort);
    }

    @Override
    @Transactional(readOnly = true)
    public BackgroundMonitoringSummaryView getMonitoringSummary(AuthenticatedPrincipal principal) {
        UUID companyId = requireCompany(principal);
        tenantContextPort.applyTransactionTenantContext(companyId);
        return buildSummary(companyId);
    }

    @Override
    @Transactional
    public PagedResponse<BackgroundJobView> listPlatformJobs(
            AuthenticatedPrincipal principal,
            UUID companyId,
            String status,
            String jobType,
            Integer page,
            Integer size,
            String sort,
            String ipAddress
    ) {
        requireSuperAdmin(principal);
        tenantContextPort.applyTransactionRlsScope("PLATFORM_ADMIN");
        PagedResponse<BackgroundJobView> result = queryJobs(companyId, status, jobType, page, size, sort);
        Map<String, Object> filters = new LinkedHashMap<>();
        if (companyId != null) {
            filters.put("companyId", companyId);
        }
        if (trimToNull(status) != null) {
            filters.put("status", trimToNull(status));
        }
        if (trimToNull(jobType) != null) {
            filters.put("jobType", trimToNull(jobType));
        }
        auditPlatformRead(principal, companyId, "PLATFORM_BACKGROUND_JOBS_VIEWED", "BackgroundJob", null, filters, ipAddress);
        return result;
    }

    @Override
    @Transactional
    public BackgroundJobDetailView getPlatformJob(
            AuthenticatedPrincipal principal,
            UUID jobId,
            String ipAddress
    ) {
        requireSuperAdmin(principal);
        tenantContextPort.applyTransactionRlsScope("PLATFORM_ADMIN");
        BackgroundJobEntity job = jobRepository.findById(jobId)
                .orElseThrow(() -> new ResourceNotFoundException("BackgroundJob", jobId));
        auditPlatformRead(
                principal,
                job.getCompanyId(),
                "PLATFORM_BACKGROUND_JOB_VIEWED",
                "BackgroundJob",
                job.getId(),
                Map.of("jobType", job.getJobType(), "status", job.getStatus().name()),
                ipAddress
        );
        return toDetail(job);
    }

    @Override
    @Transactional
    public PagedResponse<OutboxEventView> listPlatformOutboxEvents(
            AuthenticatedPrincipal principal,
            UUID companyId,
            String status,
            String eventType,
            Integer page,
            Integer size,
            String sort,
            String ipAddress
    ) {
        requireSuperAdmin(principal);
        tenantContextPort.applyTransactionRlsScope("PLATFORM_ADMIN");
        PagedResponse<OutboxEventView> result = queryOutboxEvents(companyId, status, eventType, page, size, sort);
        Map<String, Object> filters = new LinkedHashMap<>();
        if (companyId != null) {
            filters.put("companyId", companyId);
        }
        if (trimToNull(status) != null) {
            filters.put("status", trimToNull(status));
        }
        if (trimToNull(eventType) != null) {
            filters.put("eventType", trimToNull(eventType));
        }
        auditPlatformRead(principal, companyId, "PLATFORM_OUTBOX_EVENTS_VIEWED", "OutboxEvent", null, filters, ipAddress);
        return result;
    }

    @Override
    @Transactional
    public BackgroundMonitoringSummaryView getPlatformMonitoringSummary(
            AuthenticatedPrincipal principal,
            UUID companyId,
            String ipAddress
    ) {
        requireSuperAdmin(principal);
        tenantContextPort.applyTransactionRlsScope("PLATFORM_ADMIN");
        BackgroundMonitoringSummaryView summary = buildSummary(companyId);
        auditPlatformRead(
                principal,
                companyId,
                "PLATFORM_BACKGROUND_SUMMARY_VIEWED",
                "BackgroundMonitoring",
                companyId,
                companyId == null ? Map.of("scope", "PLATFORM") : Map.of("companyId", companyId),
                ipAddress
        );
        return summary;
    }

    private PagedResponse<BackgroundJobView> queryJobs(
            UUID companyId,
            String status,
            String jobType,
            Integer page,
            Integer size,
            String sort
    ) {
        BackgroundJobStatus parsedStatus = parseJobStatus(status);
        String normalizedJobType = trimToNull(jobType);
        Pageable pageable = PageableFactory.build(
                page,
                size,
                sort,
                appProperties.pagination().defaultSize(),
                appProperties.pagination().maxSize(),
                JOB_SORT_FIELDS,
                Sort.by(Sort.Direction.DESC, "createdAt")
        );
        Specification<BackgroundJobEntity> specification = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (companyId != null) {
                predicates.add(cb.equal(root.get("companyId"), companyId));
            }
            if (parsedStatus != null) {
                predicates.add(cb.equal(root.get("status"), parsedStatus));
            }
            if (normalizedJobType != null) {
                predicates.add(cb.equal(root.get("jobType"), normalizedJobType));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };
        Page<BackgroundJobView> result = jobRepository.findAll(specification, pageable).map(this::toView);
        return PagedResponse.from(result);
    }

    private PagedResponse<OutboxEventView> queryOutboxEvents(
            UUID companyId,
            String status,
            String eventType,
            Integer page,
            Integer size,
            String sort
    ) {
        OutboxEventStatus parsedStatus = parseOutboxStatus(status);
        String normalizedEventType = trimToNull(eventType);
        Pageable pageable = PageableFactory.build(
                page,
                size,
                sort,
                appProperties.pagination().defaultSize(),
                appProperties.pagination().maxSize(),
                OUTBOX_SORT_FIELDS,
                Sort.by(Sort.Direction.DESC, "createdAt")
        );
        Specification<OutboxEventEntity> specification = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (companyId != null) {
                predicates.add(cb.equal(root.get("companyId"), companyId));
            }
            if (parsedStatus != null) {
                predicates.add(cb.equal(root.get("status"), parsedStatus));
            }
            if (normalizedEventType != null) {
                predicates.add(cb.equal(root.get("eventType"), normalizedEventType));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };
        Page<OutboxEventView> result = outboxEventRepository.findAll(specification, pageable).map(this::toView);
        return PagedResponse.from(result);
    }

    private BackgroundMonitoringSummaryView buildSummary(UUID companyId) {
        Instant now = Instant.now();
        Instant longRunningCutoff = now.minus(backgroundProperties.monitoring().longRunningJobThreshold());
        Instant stuckOutboxCutoff = now.minus(backgroundProperties.outbox().staleTimeout());

        long pendingJobs = countJobs(companyId, BackgroundJobStatus.PENDING);
        long scheduledJobs = countJobs(companyId, BackgroundJobStatus.SCHEDULED);
        long processingJobs = countJobs(companyId, BackgroundJobStatus.PROCESSING);
        long retryPendingJobs = countJobs(companyId, BackgroundJobStatus.RETRY_PENDING);
        long completedJobs = countJobs(companyId, BackgroundJobStatus.COMPLETED);
        long failedJobs = countJobs(companyId, BackgroundJobStatus.FAILED);
        long cancelledJobs = countJobs(companyId, BackgroundJobStatus.CANCELLED);
        long totalJobRetries = companyId == null
                ? jobRepository.sumRetryAttempts()
                : jobRepository.sumRetryAttemptsByCompanyId(companyId);
        Instant oldestPendingJobAt = companyId == null
                ? jobRepository.findOldestPendingScheduledAt()
                : jobRepository.findOldestPendingScheduledAtByCompanyId(companyId);
        long oldestPendingJobAgeSeconds = ageSeconds(oldestPendingJobAt, now);
        long longRunningProcessingJobs = companyId == null
                ? jobRepository.countLongRunningProcessing(longRunningCutoff)
                : jobRepository.countLongRunningProcessingByCompanyId(companyId, longRunningCutoff);

        long pendingOutbox = countOutbox(companyId, OutboxEventStatus.PENDING);
        long processingOutbox = countOutbox(companyId, OutboxEventStatus.PROCESSING);
        long processedOutbox = countOutbox(companyId, OutboxEventStatus.PROCESSED);
        long failedOutbox = countOutbox(companyId, OutboxEventStatus.FAILED);
        long stuckOutbox = companyId == null
                ? outboxEventRepository.countStuckProcessing(stuckOutboxCutoff)
                : outboxEventRepository.countStuckProcessingByCompanyId(companyId, stuckOutboxCutoff);
        Instant oldestPendingOutboxAt = companyId == null
                ? outboxEventRepository.findOldestPendingCreatedAt()
                : outboxEventRepository.findOldestPendingCreatedAtByCompanyId(companyId);
        long outboxDelaySeconds = ageSeconds(oldestPendingOutboxAt, now);

        return new BackgroundMonitoringSummaryView(
                companyId,
                pendingJobs,
                scheduledJobs,
                processingJobs,
                retryPendingJobs,
                completedJobs,
                failedJobs,
                cancelledJobs,
                totalJobRetries,
                oldestPendingJobAt,
                oldestPendingJobAgeSeconds,
                longRunningProcessingJobs,
                pendingOutbox,
                processingOutbox,
                processedOutbox,
                failedOutbox,
                stuckOutbox,
                oldestPendingOutboxAt,
                outboxDelaySeconds,
                backgroundProperties.schedulingEnabled(),
                backgroundProperties.outbox().enabled(),
                backgroundProperties.jobs().enabled(),
                outboxEventProcessor.workerId(),
                backgroundJobWorker.workerId()
        );
    }

    private long countJobs(UUID companyId, BackgroundJobStatus status) {
        return companyId == null
                ? jobRepository.countByStatus(status)
                : jobRepository.countByCompanyIdAndStatus(companyId, status);
    }

    private long countOutbox(UUID companyId, OutboxEventStatus status) {
        return companyId == null
                ? outboxEventRepository.countByStatus(status)
                : outboxEventRepository.countByCompanyIdAndStatus(companyId, status);
    }

    private static long ageSeconds(Instant timestamp, Instant now) {
        if (timestamp == null || timestamp.isAfter(now)) {
            return 0L;
        }
        return Duration.between(timestamp, now).toSeconds();
    }

    private void auditPlatformRead(
            AuthenticatedPrincipal principal,
            UUID companyId,
            String action,
            String entityType,
            UUID entityId,
            Map<String, Object> details,
            String ipAddress
    ) {
        auditEventPublisher.recordImmediate(AuditEventRequest.success(
                companyId,
                principal.principalId(),
                principal.actorType(),
                action,
                entityType,
                entityId,
                null,
                details,
                ipAddress
        ));
    }

    private BackgroundJobView toView(BackgroundJobEntity job) {
        return new BackgroundJobView(
                job.getId(),
                job.getCompanyId(),
                job.getJobType(),
                job.getStatus().name(),
                job.getPriority(),
                job.getScheduledAt(),
                job.getAttemptCount(),
                job.getMaxAttempts(),
                job.getLastError(),
                job.getIdempotencyKey(),
                job.getCreatedAt(),
                job.getStartedAt(),
                job.getCompletedAt()
        );
    }

    private BackgroundJobDetailView toDetail(BackgroundJobEntity job) {
        List<BackgroundJobExecutionView> executions = executionRepository
                .findAllByJobIdOrderByAttemptNumberAsc(job.getId())
                .stream()
                .map(execution -> new BackgroundJobExecutionView(
                        execution.getId(),
                        execution.getAttemptNumber(),
                        execution.getOutcome().name(),
                        execution.getErrorMessage(),
                        execution.getWorkerId(),
                        execution.getStartedAt(),
                        execution.getFinishedAt(),
                        execution.getDurationMs()
                ))
                .toList();
        return new BackgroundJobDetailView(toView(job), executions);
    }

    private OutboxEventView toView(OutboxEventEntity event) {
        return new OutboxEventView(
                event.getId(),
                event.getCompanyId(),
                event.getAggregateType(),
                event.getAggregateId(),
                event.getEventType(),
                event.getStatus().name(),
                event.getAttemptCount(),
                event.getNextAttemptAt(),
                event.getProcessedAt(),
                event.getLastError(),
                event.getLockedAt(),
                event.getCreatedAt()
        );
    }

    private UUID requireCompany(AuthenticatedPrincipal principal) {
        if (principal == null || principal.activeCompanyId() == null) {
            throw new BadRequestException("COMPANY_CONTEXT_REQUIRED", "An active company context is required");
        }
        return principal.activeCompanyId();
    }

    private void requireSuperAdmin(AuthenticatedPrincipal principal) {
        if (principal == null || !"SUPER_ADMIN".equals(principal.actorType())) {
            throw new BadRequestException("SUPER_ADMIN_REQUIRED", "A Super Administrator principal is required");
        }
    }

    private BackgroundJobStatus parseJobStatus(String status) {
        String value = trimToNull(status);
        if (value == null) {
            return null;
        }
        try {
            return BackgroundJobStatus.valueOf(value.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException("INVALID_JOB_STATUS", "Unknown background job status: " + status);
        }
    }

    private OutboxEventStatus parseOutboxStatus(String status) {
        String value = trimToNull(status);
        if (value == null) {
            return null;
        }
        try {
            return OutboxEventStatus.valueOf(value.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException("INVALID_OUTBOX_STATUS", "Unknown outbox event status: " + status);
        }
    }

    private static String safeReason(String reason) {
        String trimmed = trimToNull(reason);
        return trimmed == null ? "" : trimmed;
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
