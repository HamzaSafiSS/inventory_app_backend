package com.company.inventory.identity.domain;

import com.company.inventory.common.domain.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "refresh_sessions")
public class RefreshSessionEntity extends BaseEntity {

    @Enumerated(EnumType.STRING)
    @Column(name = "principal_type", nullable = false, length = 30, updatable = false)
    private PrincipalType principalType;

    @Column(name = "principal_id", nullable = false, updatable = false)
    private UUID principalId;

    @Column(name = "family_id", nullable = false, updatable = false)
    private UUID familyId;

    @Column(name = "parent_session_id", updatable = false)
    private UUID parentSessionId;

    @Column(name = "replaced_by_session_id")
    private UUID replacedBySessionId;

    @Column(name = "token_hash", nullable = false, length = 64, unique = true)
    private String tokenHash;

    @Column(name = "active_company_id")
    private UUID activeCompanyId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private RefreshSessionStatus status;

    @Column(name = "revocation_reason", length = 80)
    private String revocationReason;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "last_used_at")
    private Instant lastUsedAt;

    @Column(name = "rotated_at")
    private Instant rotatedAt;

    @Column(name = "revoked_at")
    private Instant revokedAt;

    @Column(name = "ip_address", length = 64)
    private String ipAddress;

    @Column(name = "user_agent", length = 512)
    private String userAgent;

    protected RefreshSessionEntity() {
    }

    public RefreshSessionEntity(
            PrincipalType principalType,
            UUID principalId,
            UUID familyId,
            UUID parentSessionId,
            String tokenHash,
            UUID activeCompanyId,
            Instant expiresAt,
            String ipAddress,
            String userAgent,
            Instant now
    ) {
        this.principalType = principalType;
        this.principalId = principalId;
        this.familyId = familyId;
        this.parentSessionId = parentSessionId;
        this.tokenHash = tokenHash;
        this.activeCompanyId = activeCompanyId;
        this.status = RefreshSessionStatus.ACTIVE;
        this.expiresAt = expiresAt;
        this.lastUsedAt = now;
        this.ipAddress = ipAddress;
        this.userAgent = userAgent;
    }

    public void markRotated(UUID newSessionId, Instant now) {
        this.status = RefreshSessionStatus.ROTATED;
        this.replacedBySessionId = newSessionId;
        this.rotatedAt = now;
        this.lastUsedAt = now;
    }

    public void revoke(String reason, Instant now) {
        this.status = RefreshSessionStatus.REVOKED;
        this.revocationReason = reason;
        this.revokedAt = now;
    }

    public void markExpired() {
        this.status = RefreshSessionStatus.EXPIRED;
    }

    public void updateActiveCompanyId(UUID companyId) {
        this.activeCompanyId = companyId;
    }

    public PrincipalType getPrincipalType() {
        return principalType;
    }

    public UUID getPrincipalId() {
        return principalId;
    }

    public UUID getFamilyId() {
        return familyId;
    }

    public UUID getParentSessionId() {
        return parentSessionId;
    }

    public UUID getReplacedBySessionId() {
        return replacedBySessionId;
    }

    public String getTokenHash() {
        return tokenHash;
    }

    public UUID getActiveCompanyId() {
        return activeCompanyId;
    }

    public RefreshSessionStatus getStatus() {
        return status;
    }

    public String getRevocationReason() {
        return revocationReason;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public Instant getLastUsedAt() {
        return lastUsedAt;
    }

    public Instant getRotatedAt() {
        return rotatedAt;
    }

    public Instant getRevokedAt() {
        return revokedAt;
    }

    public String getIpAddress() {
        return ipAddress;
    }

    public String getUserAgent() {
        return userAgent;
    }
}

