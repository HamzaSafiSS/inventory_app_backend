package com.company.inventory.organization.domain;

import com.company.inventory.common.domain.TenantScopedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.util.UUID;

@Entity
@Table(name = "warehouses")
public class WarehouseEntity extends TenantScopedEntity {

    @Column(name = "branch_id", nullable = false)
    private UUID branchId;

    @Column(name = "warehouse_code", nullable = false, length = 50)
    private String warehouseCode;

    @Column(name = "warehouse_name", nullable = false, length = 150)
    private String warehouseName;

    @Column(name = "address", columnDefinition = "TEXT")
    private String address;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private OrganizationStatus status;

    protected WarehouseEntity() {
    }

    public WarehouseEntity(UUID companyId, UUID branchId, String warehouseCode, String warehouseName, String address) {
        assignCompanyId(companyId);
        this.branchId = branchId;
        this.warehouseCode = warehouseCode;
        this.warehouseName = warehouseName;
        this.address = address;
        this.status = OrganizationStatus.ACTIVE;
    }

    public void update(String warehouseName, String address, OrganizationStatus status) {
        if (warehouseName != null && !warehouseName.isBlank()) {
            this.warehouseName = warehouseName.trim();
        }
        if (address != null) {
            this.address = address.trim();
        }
        if (status != null) {
            this.status = status;
        }
    }

    public UUID getBranchId() {
        return branchId;
    }

    public String getWarehouseCode() {
        return warehouseCode;
    }

    public String getWarehouseName() {
        return warehouseName;
    }

    public String getAddress() {
        return address;
    }

    public OrganizationStatus getStatus() {
        return status;
    }
}

