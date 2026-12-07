package com.company.inventory.identity.domain;

import com.company.inventory.common.domain.TenantScopedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.util.UUID;

@Entity
@Table(name = "employee_invitation_locations")
public class EmployeeInvitationLocationEntity extends TenantScopedEntity {

    @Column(name = "invitation_id", nullable = false, updatable = false)
    private UUID invitationId;

    @Column(name = "branch_id", updatable = false)
    private UUID branchId;

    @Column(name = "warehouse_id", updatable = false)
    private UUID warehouseId;

    @Column(name = "assignment_type", nullable = false, length = 30, updatable = false)
    private String assignmentType;

    protected EmployeeInvitationLocationEntity() {
    }

    public EmployeeInvitationLocationEntity(
            UUID companyId,
            UUID invitationId,
            UUID branchId,
            UUID warehouseId,
            String assignmentType
    ) {
        assignCompanyId(companyId);
        this.invitationId = invitationId;
        this.branchId = branchId;
        this.warehouseId = warehouseId;
        this.assignmentType = assignmentType;
    }

    public UUID getInvitationId() {
        return invitationId;
    }

    public UUID getBranchId() {
        return branchId;
    }

    public UUID getWarehouseId() {
        return warehouseId;
    }

    public String getAssignmentType() {
        return assignmentType;
    }
}

