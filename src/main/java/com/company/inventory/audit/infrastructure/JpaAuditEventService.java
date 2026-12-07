package com.company.inventory.audit.infrastructure;

import com.company.inventory.audit.application.AuditEventFilterCriteria;
import com.company.inventory.audit.application.AuditEventPublisher;
import com.company.inventory.audit.application.AuditEventRequest;
import com.company.inventory.audit.application.AuditEventView;
import com.company.inventory.audit.application.AuditQueryService;
import com.company.inventory.audit.domain.AuditActorType;
import com.company.inventory.audit.domain.AuditEventEntity;
import com.company.inventory.audit.domain.AuditOutcome;
import com.company.inventory.common.api.PagedResponse;
import com.company.inventory.common.exception.BadRequestException;
import com.company.inventory.common.exception.ResourceNotFoundException;
import com.company.inventory.common.web.CorrelationIdFilter;
import com.company.inventory.tenant.application.TenantContextPort;
import jakarta.persistence.criteria.Predicate;
import org.slf4j.MDC;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * PostgreSQL-backed immutable audit publisher and read-only query service.
 */
@Service
class JpaAuditEventService implements AuditEventPublisher, AuditQueryService {

    private static final Set<String> SENSITIVE_KEY_FRAGMENTS = Set.of(
            "password", "secret", "token", "hash", "credential", "authorization", "cookie"
    );

    private final AuditEventRepository auditEventRepository;
    private final TenantContextPort tenantContextPort;
    private final ObjectMapper objectMapper;

    JpaAuditEventService(
            AuditEventRepository auditEventRepository,
            TenantContextPort tenantContextPort,
            ObjectMapper objectMapper
    ) {
        this.auditEventRepository = auditEventRepository;
        this.tenantContextPort = tenantContextPort;
        this.objectMapper = objectMapper;
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRED)
    public UUID record(AuditEventRequest request) {
        return persistEvent(request);
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public UUID recordImmediate(AuditEventRequest request) {
        return persistEvent(request);
    }

    @Override
    @Transactional(readOnly = true)
    public PagedResponse<AuditEventView> listCompanyAuditEvents(
            UUID companyId,
            AuditEventFilterCriteria criteria,
            Pageable pageable
    ) {
        if (companyId == null) {
            throw new BadRequestException("COMPANY_CONTEXT_REQUIRED", "Active company context is required");
        }
        tenantContextPort.applyTransactionTenantContext(companyId);
        AuditEventFilterCriteria resolvedCriteria = criteria != null ? criteria : new AuditEventFilterCriteria();
        resolvedCriteria.validateDateRange();

        Specification<AuditEventEntity> spec = buildSpec(companyId, true, resolvedCriteria);
        Page<AuditEventView> page = auditEventRepository.findAll(spec, pageable).map(this::toView);
        return PagedResponse.from(page);
    }

    @Override
    @Transactional(readOnly = true)
    public AuditEventView getCompanyAuditEvent(UUID companyId, UUID eventId) {
        if (companyId == null) {
            throw new BadRequestException("COMPANY_CONTEXT_REQUIRED", "Active company context is required");
        }
        tenantContextPort.applyTransactionTenantContext(companyId);
        return auditEventRepository.findByIdAndCompanyId(eventId, companyId)
                .map(this::toView)
                .orElseThrow(() -> new ResourceNotFoundException("AuditEvent", eventId));
    }

    @Override
    @Transactional(readOnly = true)
    public PagedResponse<AuditEventView> listPlatformAuditEvents(
            UUID companyIdFilter,
            AuditEventFilterCriteria criteria,
            Pageable pageable
    ) {
        tenantContextPort.applyTransactionRlsScope("PLATFORM_ADMIN");
        AuditEventFilterCriteria resolvedCriteria = criteria != null ? criteria : new AuditEventFilterCriteria();
        resolvedCriteria.validateDateRange();

        Specification<AuditEventEntity> spec = buildSpec(companyIdFilter, false, resolvedCriteria);
        Page<AuditEventView> page = auditEventRepository.findAll(spec, pageable).map(this::toView);
        return PagedResponse.from(page);
    }

    private UUID persistEvent(AuditEventRequest request) {
        if (request.companyId() != null) {
            tenantContextPort.applyTransactionTenantContext(request.companyId());
        }
        tenantContextPort.applyTransactionRlsScope("AUTH_FLOW");

        AuditActorType actorType = parseActorType(request.actorType());
        AuditOutcome outcome = parseOutcome(request.outcome());
        String correlationId = MDC.get(CorrelationIdFilter.CORRELATION_ID_MDC_KEY);

        AuditEventEntity entity = new AuditEventEntity(
                request.companyId(),
                request.actorUserId(),
                actorType,
                request.action(),
                request.entityType(),
                request.entityId(),
                serializeSanitizedMap(request.oldValues()),
                serializeSanitizedMap(request.newValues()),
                request.ipAddress(),
                correlationId,
                outcome,
                request.reason(),
                Instant.now()
        );
        return auditEventRepository.save(entity).getId();
    }

    private Specification<AuditEventEntity> buildSpec(
            UUID companyId,
            boolean requireCompanyMatch,
            AuditEventFilterCriteria criteria
    ) {
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (requireCompanyMatch || companyId != null) {
                predicates.add(cb.equal(root.get("companyId"), companyId));
            }
            if (criteria.getAction() != null && !criteria.getAction().isBlank()) {
                predicates.add(cb.equal(cb.upper(root.get("action")), criteria.getAction().trim().toUpperCase(Locale.ROOT)));
            }
            if (criteria.getActorUserId() != null) {
                predicates.add(cb.equal(root.get("actorUserId"), criteria.getActorUserId()));
            }
            if (criteria.getOutcome() != null && !criteria.getOutcome().isBlank()) {
                AuditOutcome outcome = parseOutcome(criteria.getOutcome());
                predicates.add(cb.equal(root.get("outcome"), outcome));
            }
            if (criteria.getFromDate() != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("occurredAt"), criteria.getFromDate()));
            }
            if (criteria.getToDate() != null) {
                predicates.add(cb.lessThanOrEqualTo(root.get("occurredAt"), criteria.getToDate()));
            }
            String search = criteria.normalizedSearch();
            if (search != null) {
                String pattern = "%" + search.toLowerCase(Locale.ROOT) + "%";
                predicates.add(cb.or(
                        cb.like(cb.lower(root.get("action")), pattern),
                        cb.like(cb.lower(root.get("entityType")), pattern)
                ));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };
    }

    private AuditEventView toView(AuditEventEntity entity) {
        return new AuditEventView(
                entity.getId(),
                entity.getCompanyId(),
                entity.getActorUserId(),
                entity.getActorType().name(),
                entity.getAction(),
                entity.getEntityType(),
                entity.getEntityId(),
                entity.getOldValues(),
                entity.getNewValues(),
                entity.getIpAddress(),
                entity.getCorrelationId(),
                entity.getOutcome().name(),
                entity.getReason(),
                entity.getOccurredAt()
        );
    }

    private AuditActorType parseActorType(String raw) {
        if (raw == null || raw.isBlank()) {
            return AuditActorType.SYSTEM;
        }
        try {
            return AuditActorType.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            return AuditActorType.SYSTEM;
        }
    }

    private AuditOutcome parseOutcome(String raw) {
        if (raw == null || raw.isBlank()) {
            return AuditOutcome.SUCCESS;
        }
        try {
            return AuditOutcome.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException("INVALID_AUDIT_OUTCOME", "Unsupported audit outcome: " + raw);
        }
    }

    private String serializeSanitizedMap(Map<String, Object> values) {
        if (values == null || values.isEmpty()) {
            return null;
        }
        Map<String, Object> sanitized = sanitizeMap(values);
        return objectMapper.writeValueAsString(sanitized);
    }

    private Map<String, Object> sanitizeMap(Map<?, ?> source) {
        Map<String, Object> result = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : source.entrySet()) {
            String key = String.valueOf(entry.getKey());
            if (isSensitiveKey(key)) {
                result.put(key, "[REDACTED]");
            } else if (entry.getValue() instanceof Map<?, ?> nested) {
                result.put(key, sanitizeMap(nested));
            } else {
                result.put(key, entry.getValue());
            }
        }
        return result;
    }

    private boolean isSensitiveKey(String key) {
        String lower = key.toLowerCase(Locale.ROOT);
        return SENSITIVE_KEY_FRAGMENTS.stream().anyMatch(lower::contains);
    }
}

