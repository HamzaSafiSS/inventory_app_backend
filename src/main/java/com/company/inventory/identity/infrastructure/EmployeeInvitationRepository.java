package com.company.inventory.identity.infrastructure;

import com.company.inventory.identity.domain.EmployeeInvitationEntity;
import com.company.inventory.identity.domain.EmployeeInvitationLocationEntity;
import com.company.inventory.identity.domain.EmployeeInvitationRoleEntity;
import com.company.inventory.identity.domain.InvitationStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface EmployeeInvitationRepository extends JpaRepository<EmployeeInvitationEntity, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT i FROM EmployeeInvitationEntity i WHERE i.tokenHash = :tokenHash")
    Optional<EmployeeInvitationEntity> findByTokenHashForUpdate(@Param("tokenHash") String tokenHash);

    List<EmployeeInvitationEntity> findAllByCompanyIdOrderByCreatedAtDesc(UUID companyId);

    Optional<EmployeeInvitationEntity> findByIdAndCompanyId(UUID id, UUID companyId);

    @Query("""
            SELECT CASE WHEN COUNT(i) > 0 THEN true ELSE false END
            FROM EmployeeInvitationEntity i
            WHERE i.companyId = :companyId
              AND LOWER(i.invitedEmail) = LOWER(:email)
              AND i.status = :status
            """)
    boolean existsPendingInvitation(
            @Param("companyId") UUID companyId,
            @Param("email") String email,
            @Param("status") InvitationStatus status
    );
}

