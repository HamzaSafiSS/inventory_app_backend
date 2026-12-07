package com.company.inventory.identity.domain;

import com.company.inventory.common.domain.TenantScopedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "employee_invitations")
public class EmployeeInvitationEntity extends TenantScopedEntity {

    @Column(name = "invited_email", nullable = false, length = 255)
    private String invitedEmail;

    @Column(name = "invited_full_name", length = 150)
    private String invitedFullName;

    @Column(name = "invited_by_user_id", nullable = false, updatable = false)
    private UUID invitedByUserId;

    @Column(name = "target_user_id")
    private UUID targetUserId;

    @Column(name = "token_hash", nullable = false, length = 64, unique = true)
    private String tokenHash;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private InvitationStatus status;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "accepted_at")
    private Instant acceptedAt;

    @Column(name = "revoked_at")
    private Instant revokedAt;

    protected EmployeeInvitationEntity() {
    }

    public EmployeeInvitationEntity(
            UUID companyId,
            String invitedEmail,
            String invitedFullName,
            UUID invitedByUserId,
            UUID targetUserId,
            String tokenHash,
            Instant expiresAt
    ) {
        assignCompanyId(companyId);
        this.invitedEmail = invitedEmail;
        this.invitedFullName = invitedFullName;
        this.invitedByUserId = invitedByUserId;
        this.targetUserId = targetUserId;
        this.tokenHash = tokenHash;
        this.status = InvitationStatus.PENDING;
        this.expiresAt = expiresAt;
    }

    public void markAccepted(UUID acceptedUserId, Instant now) {
        this.status = InvitationStatus.ACCEPTED;
        this.targetUserId = acceptedUserId;
        this.acceptedAt = now;
    }

    public void revoke(Instant now) {
        this.status = InvitationStatus.REVOKED;
        this.revokedAt = now;
    }

    public void markExpired() {
        this.status = InvitationStatus.EXPIRED;
    }

    public String getInvitedEmail() {
        return invitedEmail;
    }

    public String getInvitedFullName() {
        return invitedFullName;
    }

    public UUID getInvitedByUserId() {
        return invitedByUserId;
    }

    public UUID getTargetUserId() {
        return targetUserId;
    }

    public String getTokenHash() {
        return tokenHash;
    }

    public InvitationStatus getStatus() {
        return status;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public Instant getAcceptedAt() {
        return acceptedAt;
    }

    public Instant getRevokedAt() {
        return revokedAt;
    }
}

