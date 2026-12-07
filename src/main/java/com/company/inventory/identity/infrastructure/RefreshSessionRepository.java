package com.company.inventory.identity.infrastructure;

import com.company.inventory.identity.domain.PrincipalType;
import com.company.inventory.identity.domain.RefreshSessionEntity;
import com.company.inventory.identity.domain.RefreshSessionStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface RefreshSessionRepository extends JpaRepository<RefreshSessionEntity, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT rs FROM RefreshSessionEntity rs WHERE rs.tokenHash = :tokenHash")
    Optional<RefreshSessionEntity> findByTokenHashForUpdate(@Param("tokenHash") String tokenHash);

    Optional<RefreshSessionEntity> findByTokenHash(String tokenHash);

    List<RefreshSessionEntity> findAllByFamilyIdAndStatus(UUID familyId, RefreshSessionStatus status);

    List<RefreshSessionEntity> findAllByPrincipalTypeAndPrincipalIdAndStatusAndExpiresAtAfterOrderByCreatedAtDesc(
            PrincipalType principalType,
            UUID principalId,
            RefreshSessionStatus status,
            Instant now
    );

    List<RefreshSessionEntity> findAllByPrincipalTypeAndPrincipalIdAndStatus(
            PrincipalType principalType,
            UUID principalId,
            RefreshSessionStatus status
    );

    Optional<RefreshSessionEntity> findByIdAndPrincipalTypeAndPrincipalId(
            UUID id,
            PrincipalType principalType,
            UUID principalId
    );
}

