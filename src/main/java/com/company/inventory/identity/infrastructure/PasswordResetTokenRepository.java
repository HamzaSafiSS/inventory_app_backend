package com.company.inventory.identity.infrastructure;

import com.company.inventory.identity.domain.PasswordResetTokenEntity;
import com.company.inventory.identity.domain.PrincipalType;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface PasswordResetTokenRepository extends JpaRepository<PasswordResetTokenEntity, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT t FROM PasswordResetTokenEntity t WHERE t.tokenHash = :tokenHash AND t.principalType = :principalType")
    Optional<PasswordResetTokenEntity> findForUpdate(
            @Param("tokenHash") String tokenHash,
            @Param("principalType") PrincipalType principalType
    );

    List<PasswordResetTokenEntity> findAllByPrincipalTypeAndPrincipalIdAndUsedAtIsNullAndRevokedAtIsNull(
            PrincipalType principalType,
            UUID principalId
    );
}

