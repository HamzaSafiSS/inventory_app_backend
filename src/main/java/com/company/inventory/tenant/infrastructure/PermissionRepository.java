package com.company.inventory.tenant.infrastructure;

import com.company.inventory.tenant.domain.PermissionEntity;
import com.company.inventory.tenant.domain.PermissionScope;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

interface PermissionRepository extends JpaRepository<PermissionEntity, UUID> {

    List<PermissionEntity> findAllByPermissionScopeOrderByModuleNameAscPermissionCodeAsc(PermissionScope scope);

    List<PermissionEntity> findAllByOrderByPermissionScopeAscModuleNameAscPermissionCodeAsc();

    List<PermissionEntity> findAllByPermissionCodeIn(Collection<String> permissionCodes);
}

