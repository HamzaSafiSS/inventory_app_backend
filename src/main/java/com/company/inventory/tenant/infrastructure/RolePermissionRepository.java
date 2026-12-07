package com.company.inventory.tenant.infrastructure;

import com.company.inventory.tenant.domain.RolePermissionEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

interface RolePermissionRepository extends JpaRepository<RolePermissionEntity, UUID> {

    List<RolePermissionEntity> findAllByRoleIdIn(Collection<UUID> roleIds);
}

