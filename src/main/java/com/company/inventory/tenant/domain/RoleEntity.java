package com.company.inventory.tenant.domain;

import com.company.inventory.common.domain.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.util.UUID;

@Entity
@Table(name = "roles")
public class RoleEntity extends BaseEntity {

    @Column(name = "company_id", updatable = false)
    private UUID companyId;

    @Column(name = "role_code", nullable = false, length = 80)
    private String roleCode;

    @Column(name = "role_name", nullable = false, length = 120)
    private String roleName;

    @Column(name = "description", columnDefinition = "TEXT")
    private String description;

    @Enumerated(EnumType.STRING)
    @Column(name = "role_scope", nullable = false, length = 30)
    private RoleScope roleScope;

    @Column(name = "is_system_defined", nullable = false)
    private boolean systemDefined;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private RoleStatus status;

    protected RoleEntity() {
    }

    public RoleEntity(
            UUID companyId,
            String roleCode,
            String roleName,
            String description,
            RoleScope roleScope,
            boolean systemDefined
    ) {
        this.companyId = companyId;
        this.roleCode = roleCode;
        this.roleName = roleName;
        this.description = description;
        this.roleScope = roleScope;
        this.systemDefined = systemDefined;
        this.status = RoleStatus.ACTIVE;
    }

    public UUID getCompanyId() {
        return companyId;
    }

    public String getRoleCode() {
        return roleCode;
    }

    public String getRoleName() {
        return roleName;
    }

    public String getDescription() {
        return description;
    }

    public RoleScope getRoleScope() {
        return roleScope;
    }

    public boolean isSystemDefined() {
        return systemDefined;
    }

    public RoleStatus getStatus() {
        return status;
    }
}

