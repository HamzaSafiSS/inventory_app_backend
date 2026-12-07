package com.company.inventory.tenant.domain;

import com.company.inventory.common.domain.TenantScopedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "membership_roles")
public class MembershipRoleEntity extends TenantScopedEntity {

    @Column(name = "membership_id", nullable = false, updatable = false)
    private UUID membershipId;

    @Column(name = "role_id", nullable = false, updatable = false)
    private UUID roleId;

    @Column(name = "assigned_by_user_id")
    private UUID assignedByUserId;

    @Column(name = "assigned_at", nullable = false)
    private Instant assignedAt;

    protected MembershipRoleEntity() {
    }

    public MembershipRoleEntity(UUID companyId, UUID membershipId, UUID roleId, UUID assignedByUserId, Instant assignedAt) {
        assignCompanyId(companyId);
        this.membershipId = membershipId;
        this.roleId = roleId;
        this.assignedByUserId = assignedByUserId;
        this.assignedAt = assignedAt != null ? assignedAt : Instant.now();
    }

    public UUID getMembershipId() {
        return membershipId;
    }

    public UUID getRoleId() {
        return roleId;
    }

    public UUID getAssignedByUserId() {
        return assignedByUserId;
    }

    public Instant getAssignedAt() {
        return assignedAt;
    }
}

