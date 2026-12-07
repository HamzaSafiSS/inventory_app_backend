package com.company.inventory.organization.domain;

import com.company.inventory.common.domain.TenantScopedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.util.UUID;

@Entity
@Table(name = "branches")
public class BranchEntity extends TenantScopedEntity {

    @Column(name = "branch_code", nullable = false, length = 50)
    private String branchCode;

    @Column(name = "branch_name", nullable = false, length = 150)
    private String branchName;

    @Column(name = "address", columnDefinition = "TEXT")
    private String address;

    @Column(name = "phone_number", length = 32)
    private String phoneNumber;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private OrganizationStatus status;

    protected BranchEntity() {
    }

    public BranchEntity(UUID companyId, String branchCode, String branchName, String address, String phoneNumber) {
        assignCompanyId(companyId);
        this.branchCode = branchCode;
        this.branchName = branchName;
        this.address = address;
        this.phoneNumber = phoneNumber;
        this.status = OrganizationStatus.ACTIVE;
    }

    public void update(String branchName, String address, String phoneNumber, OrganizationStatus status) {
        if (branchName != null && !branchName.isBlank()) {
            this.branchName = branchName.trim();
        }
        if (address != null) {
            this.address = address.trim();
        }
        if (phoneNumber != null) {
            this.phoneNumber = phoneNumber.trim();
        }
        if (status != null) {
            this.status = status;
        }
    }

    public String getBranchCode() {
        return branchCode;
    }

    public String getBranchName() {
        return branchName;
    }

    public String getAddress() {
        return address;
    }

    public String getPhoneNumber() {
        return phoneNumber;
    }

    public OrganizationStatus getStatus() {
        return status;
    }
}

