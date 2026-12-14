package com.company.inventory.background.infrastructure;

import com.company.inventory.background.application.BackgroundJobRequest;
import com.company.inventory.background.application.BackgroundJobScheduler;
import com.company.inventory.background.application.BackgroundProperties;
import com.company.inventory.common.web.CorrelationIdFilter;
import com.company.inventory.tenant.application.TenantContextPort;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Persists background jobs inside the caller's transaction and enforces enqueue idempotency.
 */
@Service
class TransactionalBackgroundJobScheduler implements BackgroundJobScheduler {

    private final BackgroundJobRepository jobRepository;
    private final BackgroundProperties properties;
    private final TenantContextPort tenantContextPort;
    private final ObjectMapper objectMapper;

    TransactionalBackgroundJobScheduler(
            BackgroundJobRepository jobRepository,
            BackgroundProperties properties,
            TenantContextPort tenantContextPort,
            ObjectMapper objectMapper
    ) {
        this.jobRepository = jobRepository;
        this.properties = properties;
        this.tenantContextPort = tenantContextPort;
        this.objectMapper = objectMapper;
    }

    @Override
    @Transactional
    public UUID enqueue(BackgroundJobRequest request) {
        if (request.companyId() != null) {
            tenantContextPort.applyTransactionTenantContext(request.companyId());
        } else {
            tenantContextPort.applyTransactionRlsScope("PLATFORM_ADMIN");
        }
        if (request.idempotencyKey() != null) {
            Optional<BackgroundJobEntity> existing = request.companyId() != null
                    ? jobRepository.findByCompanyIdAndIdempotencyKey(request.companyId(), request.idempotencyKey())
                    : jobRepository.findByCompanyIdIsNullAndIdempotencyKey(request.idempotencyKey());
            if (existing.isPresent()) {
                return existing.get().getId();
            }
        }
        String payload = request.payload() instanceof String rawJson
                ? rawJson
                : request.payload() == null ? null : objectMapper.writeValueAsString(request.payload());
        int maxAttempts = request.maxAttempts() != null
                ? request.maxAttempts()
                : properties.jobs().maxAttempts();
        BackgroundJobEntity job = new BackgroundJobEntity(
                request.companyId(),
                request.jobType(),
                payload,
                request.priority(),
                request.scheduledAt(),
                maxAttempts,
                request.idempotencyKey(),
                MDC.get(CorrelationIdFilter.CORRELATION_ID_MDC_KEY),
                Instant.now()
        );
        return jobRepository.save(job).getId();
    }
}
