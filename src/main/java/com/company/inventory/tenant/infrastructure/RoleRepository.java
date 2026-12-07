package com.company.inventory.tenant.infrastructure;

import com.company.inventory.tenant.domain.RoleEntity;
import com.company.inventory.tenant.domain.RoleScope;
import com.company.inventory.tenant.domain.RoleStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface RoleRepository extends JpaRepository<RoleEntity, UUID> {

    @Query("""
            SELECT r FROM RoleEntity r
            WHERE r.roleScope = :scope
              AND r.status = :status
              AND (r.companyId IS NULL OR r.companyId = :companyId)
            ORDER BY r.systemDefined DESC, r.roleCode ASC
            """)
    List<RoleEntity> findAccessibleRoles(
            @Param("companyId") UUID companyId,
            @Param("scope") RoleScope scope,
            @Param("status") RoleStatus status
    );

    Optional<RoleEntity> findByRoleCodeAndCompanyIdIsNull(String roleCode);

    List<RoleEntity> findAllByIdIn(Collection<UUID> ids);

    boolean existsByCompanyIdAndRoleCodeIgnoreCase(UUID companyId, String roleCode);

    @Query("""
            SELECT r FROM RoleEntity r
            WHERE r.companyId IS NULL
              AND r.roleScope = :scope
              AND r.status = :status
              AND r.roleCode IN :roleCodes
            """)
    List<RoleEntity> findSystemRolesByCodes(
            @Param("scope") RoleScope scope,
            @Param("status") RoleStatus status,
            @Param("roleCodes") Collection<String> roleCodes
    );

    @Query("""
            SELECT r FROM RoleEntity r
            WHERE r.roleScope = :scope
              AND r.status = :status
              AND r.roleCode IN :roleCodes
              AND (r.companyId IS NULL OR r.companyId = :companyId)
            """)
    List<RoleEntity> findCompanyRolesByCodes(
            @Param("companyId") UUID companyId,
            @Param("scope") RoleScope scope,
            @Param("status") RoleStatus status,
            @Param("roleCodes") Collection<String> roleCodes
    );
}

