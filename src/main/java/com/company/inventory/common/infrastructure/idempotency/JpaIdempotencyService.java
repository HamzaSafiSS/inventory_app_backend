package com.company.inventory.common.infrastructure.idempotency;

import com.company.inventory.common.application.idempotency.IdempotencyResult;
import com.company.inventory.common.application.idempotency.IdempotencyService;
import com.company.inventory.common.config.AppProperties;
import com.company.inventory.common.exception.BadRequestException;
import com.company.inventory.common.exception.ConflictException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * PostgreSQL-backed {@link IdempotencyService} guaranteeing duplicate-request protection,
 * payload-hash verification, and safe transaction rollback on failure.
 */
@Service
class JpaIdempotencyService implements IdempotencyService {

    private static final int MAX_KEY_LENGTH = 128;
    private static final String PLATFORM_SCOPE = "PLATFORM";

    private final IdempotencyRecordRepository repository;
    private final ObjectMapper objectMapper;
    private final AppProperties appProperties;
    private final Clock clock;

    @Autowired
    JpaIdempotencyService(
            IdempotencyRecordRepository repository,
            ObjectMapper objectMapper,
            AppProperties appProperties
    ) {
        this(repository, objectMapper, appProperties, Clock.systemUTC());
    }

    JpaIdempotencyService(
            IdempotencyRecordRepository repository,
            ObjectMapper objectMapper,
            AppProperties appProperties,
            Clock clock
    ) {
        this.repository = repository;
        this.objectMapper = objectMapper;
        this.appProperties = appProperties;
        this.clock = clock;
    }

    @Override
    @Transactional
    public <T> IdempotencyResult<T> execute(
            UUID companyId,
            String operationKey,
            String idempotencyKey,
            Object requestPayload,
            int successStatus,
            Class<T> responseType,
            Supplier<T> action
    ) {
        if (operationKey == null || operationKey.isBlank()) {
            throw new IllegalArgumentException("operationKey must not be blank");
        }
        String normalizedKey = validateAndNormalizeKey(idempotencyKey);
        String scopeKey = companyId != null ? companyId.toString() : PLATFORM_SCOPE;
        String requestHash = hashPayload(requestPayload);
        Instant now = Instant.now(clock);

        Optional<IdempotencyRecordEntity> existingOpt =
                repository.findByScopeKeyAndOperationKeyAndIdempotencyKey(scopeKey, operationKey, normalizedKey);

        if (existingOpt.isPresent()) {
            IdempotencyRecordEntity existing = existingOpt.get();
            if (existing.getExpiresAt().isAfter(now)) {
                return handleExistingActiveRecord(existing, requestHash, responseType);
            }
            repository.delete(existing);
            repository.flush();
        }

        Instant expiresAt = now.plus(appProperties.idempotency().ttlHours(), ChronoUnit.HOURS);
        IdempotencyRecordEntity record = new IdempotencyRecordEntity(
                scopeKey,
                companyId,
                operationKey,
                normalizedKey,
                requestHash,
                expiresAt
        );

        try {
            record = repository.saveAndFlush(record);
        } catch (DataIntegrityViolationException ex) {
            throw new ConflictException(
                    "IDEMPOTENCY_CONFLICT",
                    "A request with this Idempotency-Key is already being processed"
            );
        }

        T result = action.get();
        String serializedBody = serializePayload(result);
        int resolvedStatus = record.getResponseStatus() != null ? record.getResponseStatus() : successStatus;
        record.markCompleted(resolvedStatus, serializedBody);
        repository.save(record);

        return new IdempotencyResult<>(false, successStatus, result);
    }

    private <T> IdempotencyResult<T> handleExistingActiveRecord(
            IdempotencyRecordEntity existing,
            String requestHash,
            Class<T> responseType
    ) {
        if (!existing.getRequestHash().equals(requestHash)) {
            throw new ConflictException(
                    "IDEMPOTENCY_KEY_REUSED",
                    "Idempotency-Key was already used with a different request payload"
            );
        }
        if (existing.getStatus() == IdempotencyStatus.COMPLETED) {
            T payload = deserializePayload(existing.getResponseBody(), responseType);
            int status = existing.getResponseStatus() != null ? existing.getResponseStatus() : 200;
            return new IdempotencyResult<>(true, status, payload);
        }
        throw new ConflictException(
                "IDEMPOTENCY_CONFLICT",
                "A previous request with this Idempotency-Key is still in progress or did not complete"
        );
    }

    private String validateAndNormalizeKey(String idempotencyKey) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new BadRequestException("MISSING_IDEMPOTENCY_KEY", "Idempotency-Key header is required");
        }
        String trimmed = idempotencyKey.trim();
        if (trimmed.length() > MAX_KEY_LENGTH) {
            throw new BadRequestException(
                    "INVALID_IDEMPOTENCY_KEY",
                    "Idempotency-Key must not exceed " + MAX_KEY_LENGTH + " characters"
            );
        }
        return trimmed;
    }

    private String hashPayload(Object requestPayload) {
        String canonical = requestPayload == null ? "" : serializePayload(requestPayload);
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hashed = digest.digest(canonical.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hashed);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 algorithm unavailable", ex);
        }
    }

    private String serializePayload(Object payload) {
        if (payload == null) {
            return "";
        }
        return objectMapper.writeValueAsString(payload);
    }

    private <T> T deserializePayload(String body, Class<T> responseType) {
        if (responseType == Void.class || body == null || body.isBlank()) {
            return null;
        }
        return objectMapper.readValue(body, responseType);
    }
}

