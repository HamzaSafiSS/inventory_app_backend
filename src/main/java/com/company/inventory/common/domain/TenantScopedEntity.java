package com.company.inventory.common.domain;

import jakarta.persistence.Column;
import jakarta.persistence.MappedSuperclass;

import java.util.UUID;

/**
 * Base class for company-owned entities requiring immutable tenant ownership ({@code company_id}).
 */
@MappedSuperclass
public abstract class TenantScopedEntity extends BaseEntity {

    @Column(name = "company_id", nullable = false, updatable = false)
    private UUID companyId;

    protected void assignCompanyId(UUID companyId) {
        if (companyId == null) {
            throw new IllegalArgumentException("companyId must not be null for tenant-scoped entities");
        }
        if (this.companyId != null && !this.companyId.equals(companyId)) {
            throw new IllegalStateException("Tenant companyId cannot be reassigned once initialized");
        }
        this.companyId = companyId;
    }

    public UUID getCompanyId() {
        return companyId;
    }
}

