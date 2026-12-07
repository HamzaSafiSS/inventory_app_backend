package com.company.inventory.tenant.domain;

import com.company.inventory.common.domain.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

@Entity
@Table(name = "permissions")
public class PermissionEntity extends BaseEntity {

    @Column(name = "permission_code", nullable = false, length = 100, unique = true)
    private String permissionCode;

    @Column(name = "permission_name", nullable = false, length = 150)
    private String permissionName;

    @Column(name = "description", columnDefinition = "TEXT")
    private String description;

    @Column(name = "module_name", nullable = false, length = 60)
    private String moduleName;

    @Enumerated(EnumType.STRING)
    @Column(name = "permission_scope", nullable = false, length = 30)
    private PermissionScope permissionScope;

    protected PermissionEntity() {
    }

    public String getPermissionCode() {
        return permissionCode;
    }

    public String getPermissionName() {
        return permissionName;
    }

    public String getDescription() {
        return description;
    }

    public String getModuleName() {
        return moduleName;
    }

    public PermissionScope getPermissionScope() {
        return permissionScope;
    }
}

