package com.company.inventory.tenant.domain;

import com.company.inventory.common.domain.TenantScopedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "memberships")
public class MembershipEntity extends TenantScopedEntity {

    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private MembershipStatus status;

    @Column(name = "joined_at")
    private Instant joinedAt;

    @Column(name = "invited_by_user_id")
    private UUID invitedByUserId;

    @Column(name = "deactivated_at")
    private Instant deactivatedAt;

    protected MembershipEntity() {
    }

    public MembershipEntity(
            UUID companyId,
            UUID userId,
            MembershipStatus status,
            Instant joinedAt,
            UUID invitedByUserId
    ) {
        assignCompanyId(companyId);
        this.userId = userId;
        this.status = status;
        this.joinedAt = joinedAt;
        this.invitedByUserId = invitedByUserId;
    }

    public void activate(Instant now) {
        this.status = MembershipStatus.ACTIVE;
        if (this.joinedAt == null) {
            this.joinedAt = now;
        }
        this.deactivatedAt = null;
    }

    public void deactivate(Instant now) {
        this.status = MembershipStatus.INACTIVE;
        this.deactivatedAt = now;
    }

    public void suspend(Instant now) {
        this.status = MembershipStatus.SUSPENDED;
        this.deactivatedAt = now;
    }

    public UUID getUserId() {
        return userId;
    }

    public MembershipStatus getStatus() {
        return status;
    }

    public Instant getJoinedAt() {
        return joinedAt;
    }

    public UUID getInvitedByUserId() {
        return invitedByUserId;
    }

    public Instant getDeactivatedAt() {
        return deactivatedAt;
    }
}

