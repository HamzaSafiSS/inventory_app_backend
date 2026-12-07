package com.company.inventory.common.infrastructure.idempotency;

import com.company.inventory.common.domain.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * JPA entity persisting idempotency keys and serialized outcomes in {@code idempotency_records}.
 */
@Entity
@Table(name = "idempotency_records")
public class IdempotencyRecordEntity extends BaseEntity {

    @Column(name = "scope_key", nullable = false, length = 64, updatable = false)
    private String scopeKey;

    @Column(name = "company_id", updatable = false)
    private UUID companyId;

    @Column(name = "operation_key", nullable = false, length = 120, updatable = false)
    private String operationKey;

    @Column(name = "idempotency_key", nullable = false, length = 128, updatable = false)
    private String idempotencyKey;

    @Column(name = "request_hash", nullable = false, length = 64)
    private String requestHash;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private IdempotencyStatus status;

    @Column(name = "response_status")
    private Integer responseStatus;

    @Column(name = "response_body", columnDefinition = "TEXT")
    private String responseBody;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    protected IdempotencyRecordEntity() {
    }

    IdempotencyRecordEntity(
            String scopeKey,
            UUID companyId,
            String operationKey,
            String idempotencyKey,
            String requestHash,
            Instant expiresAt
    ) {
        this.scopeKey = scopeKey;
        this.companyId = companyId;
        this.operationKey = operationKey;
        this.idempotencyKey = idempotencyKey;
        this.requestHash = requestHash;
        this.status = IdempotencyStatus.IN_PROGRESS;
        this.expiresAt = expiresAt;
    }

    void markCompleted(int responseStatus, String responseBody) {
        this.status = IdempotencyStatus.COMPLETED;
        this.responseStatus = responseStatus;
        this.responseBody = responseBody;
    }

    void markFailed() {
        this.status = IdempotencyStatus.FAILED;
    }

    public String getScopeKey() {
        return scopeKey;
    }

    public UUID getCompanyId() {
        return companyId;
    }

    public String getOperationKey() {
        return operationKey;
    }

    public String getIdempotencyKey() {
        return idempotencyKey;
    }

    public String getRequestHash() {
        return requestHash;
    }

    public IdempotencyStatus getStatus() {
        return status;
    }

    public Integer getResponseStatus() {
        return responseStatus;
    }

    public String getResponseBody() {
        return responseBody;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }
}

