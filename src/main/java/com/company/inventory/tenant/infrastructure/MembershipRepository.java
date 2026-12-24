package com.company.inventory.tenant.infrastructure;

import com.company.inventory.tenant.domain.MembershipEntity;
import com.company.inventory.tenant.domain.MembershipStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface MembershipRepository extends JpaRepository<MembershipEntity, UUID> {

    List<MembershipEntity> findAllByUserIdOrderByCreatedAtAsc(UUID userId);

    List<MembershipEntity> findAllByUserIdAndStatusOrderByCreatedAtAsc(UUID userId, MembershipStatus status);

    Optional<MembershipEntity> findByUserIdAndCompanyId(UUID userId, UUID companyId);

    Optional<MembershipEntity> findByIdAndCompanyId(UUID id, UUID companyId);

    boolean existsByIdAndCompanyId(UUID id, UUID companyId);

    Page<MembershipEntity> findAllByCompanyId(UUID companyId, Pageable pageable);

    @Query("""
            SELECT m FROM MembershipEntity m
            WHERE m.companyId = :companyId
              AND NOT EXISTS (
                  SELECT 1 FROM MembershipRoleEntity mr
                  JOIN RoleEntity r ON r.id = mr.roleId
                  WHERE mr.companyId = :companyId
                    AND mr.membershipId = m.id
                    AND (
                        r.roleCode IN :excludedRoleCodes
                        OR (:excludeCustomRoles = TRUE AND r.systemDefined = FALSE)
                    )
              )
            """)
    Page<MembershipEntity> findAllByCompanyIdExcludingRoles(
            @Param("companyId") UUID companyId,
            @Param("excludedRoleCodes") Collection<String> excludedRoleCodes,
            @Param("excludeCustomRoles") boolean excludeCustomRoles,
            Pageable pageable
    );
}

