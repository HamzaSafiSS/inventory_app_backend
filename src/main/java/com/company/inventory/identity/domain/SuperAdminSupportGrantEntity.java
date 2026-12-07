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
@Table(name = "super_admin_support_grants")
public class SuperAdminSupportGrantEntity extends BaseEntity {

    @Column(name = "super_admin_user_id", nullable = false, updatable = false)
    private UUID superAdminUserId;

    @Column(name = "company_id", nullable = false, updatable = false)
    private UUID companyId;

    @Column(name = "justification", nullable = false, columnDefinition = "TEXT")
    private String justification;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private SupportGrantStatus status;

    @Column(name = "granted_at", nullable = false)
    private Instant grantedAt;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "revoked_at")
    private Instant revokedAt;

    protected SuperAdminSupportGrantEntity() {
    }

    public SuperAdminSupportGrantEntity(
            UUID superAdminUserId,
            UUID companyId,
            String justification,
            Instant grantedAt,
            Instant expiresAt
    ) {
        this.superAdminUserId = superAdminUserId;
        this.companyId = companyId;
        this.justification = justification;
        this.status = SupportGrantStatus.ACTIVE;
        this.grantedAt = grantedAt;
        this.expiresAt = expiresAt;
    }

    public boolean isActive(Instant now) {
        return status == SupportGrantStatus.ACTIVE && expiresAt.isAfter(now);
    }

    public void revoke(Instant now) {
        this.status = SupportGrantStatus.REVOKED;
        this.revokedAt = now;
    }

    public UUID getSuperAdminUserId() {
        return superAdminUserId;
    }

    public UUID getCompanyId() {
        return companyId;
    }

    public String getJustification() {
        return justification;
    }

    public SupportGrantStatus getStatus() {
        return status;
    }

    public Instant getGrantedAt() {
        return grantedAt;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public Instant getRevokedAt() {
        return revokedAt;
    }
}

