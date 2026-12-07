package com.company.inventory.organization.domain;

import com.company.inventory.common.domain.TenantScopedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.util.UUID;

@Entity
@Table(name = "location_assignments")
public class LocationAssignmentEntity extends TenantScopedEntity {

    @Column(name = "membership_id", nullable = false, updatable = false)
    private UUID membershipId;

    @Column(name = "branch_id", updatable = false)
    private UUID branchId;

    @Column(name = "warehouse_id", updatable = false)
    private UUID warehouseId;

    @Enumerated(EnumType.STRING)
    @Column(name = "assignment_type", nullable = false, length = 30, updatable = false)
    private LocationAssignmentType assignmentType;

    protected LocationAssignmentEntity() {
    }

    public LocationAssignmentEntity(
            UUID companyId,
            UUID membershipId,
            UUID branchId,
            UUID warehouseId,
            LocationAssignmentType assignmentType
    ) {
        assignCompanyId(companyId);
        this.membershipId = membershipId;
        this.branchId = branchId;
        this.warehouseId = warehouseId;
        this.assignmentType = assignmentType;
    }

    public UUID getMembershipId() {
        return membershipId;
    }

    public UUID getBranchId() {
        return branchId;
    }

    public UUID getWarehouseId() {
        return warehouseId;
    }

    public LocationAssignmentType getAssignmentType() {
        return assignmentType;
    }
}

