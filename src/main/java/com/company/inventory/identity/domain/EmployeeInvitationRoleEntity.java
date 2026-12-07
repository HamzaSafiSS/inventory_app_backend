package com.company.inventory.identity.domain;

import com.company.inventory.common.domain.TenantScopedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.util.UUID;

@Entity
@Table(name = "employee_invitation_roles")
public class EmployeeInvitationRoleEntity extends TenantScopedEntity {

    @Column(name = "invitation_id", nullable = false, updatable = false)
    private UUID invitationId;

    @Column(name = "role_id", nullable = false, updatable = false)
    private UUID roleId;

    protected EmployeeInvitationRoleEntity() {
    }

    public EmployeeInvitationRoleEntity(UUID companyId, UUID invitationId, UUID roleId) {
        assignCompanyId(companyId);
        this.invitationId = invitationId;
        this.roleId = roleId;
    }

    public UUID getInvitationId() {
        return invitationId;
    }

    public UUID getRoleId() {
        return roleId;
    }
}

