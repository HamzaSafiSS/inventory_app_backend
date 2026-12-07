package com.company.inventory.identity.infrastructure;

import com.company.inventory.identity.domain.AccountActivationTokenEntity;
import com.company.inventory.identity.domain.PrincipalType;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface AccountActivationTokenRepository extends JpaRepository<AccountActivationTokenEntity, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT t FROM AccountActivationTokenEntity t WHERE t.tokenHash = :tokenHash AND t.principalType = :principalType")
    Optional<AccountActivationTokenEntity> findForUpdate(
            @Param("tokenHash") String tokenHash,
            @Param("principalType") PrincipalType principalType
    );

    List<AccountActivationTokenEntity> findAllByPrincipalTypeAndPrincipalIdAndUsedAtIsNullAndRevokedAtIsNull(
            PrincipalType principalType,
            UUID principalId
    );
}

