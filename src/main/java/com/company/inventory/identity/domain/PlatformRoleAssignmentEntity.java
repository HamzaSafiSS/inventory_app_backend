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
@Table(name = "platform_role_assignments")
public class PlatformRoleAssignmentEntity extends BaseEntity {

    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    @Column(name = "role_id", nullable = false, updatable = false)
    private UUID roleId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private PlatformAssignmentStatus status;

    @Column(name = "assigned_by_user_id")
    private UUID assignedByUserId;

    @Column(name = "assigned_at", nullable = false)
    private Instant assignedAt;

    @Column(name = "revoked_at")
    private Instant revokedAt;

    protected PlatformRoleAssignmentEntity() {
    }

    public PlatformRoleAssignmentEntity(UUID userId, UUID roleId, UUID assignedByUserId, Instant assignedAt) {
        this.userId = userId;
        this.roleId = roleId;
        this.status = PlatformAssignmentStatus.ACTIVE;
        this.assignedByUserId = assignedByUserId;
        this.assignedAt = assignedAt != null ? assignedAt : Instant.now();
    }

    public void revoke(Instant now) {
        this.status = PlatformAssignmentStatus.REVOKED;
        this.revokedAt = now;
    }

    public UUID getUserId() {
        return userId;
    }

    public UUID getRoleId() {
        return roleId;
    }

    public PlatformAssignmentStatus getStatus() {
        return status;
    }

    public UUID getAssignedByUserId() {
        return assignedByUserId;
    }

    public Instant getAssignedAt() {
        return assignedAt;
    }

    public Instant getRevokedAt() {
        return revokedAt;
    }
}

