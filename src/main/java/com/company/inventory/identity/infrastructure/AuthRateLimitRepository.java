package com.company.inventory.identity.infrastructure;

import com.company.inventory.identity.domain.AuthRateLimitEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

interface AuthRateLimitRepository extends JpaRepository<AuthRateLimitEntity, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM AuthRateLimitEntity r WHERE r.rateKey = :rateKey")
    Optional<AuthRateLimitEntity> findByRateKeyForUpdate(@Param("rateKey") String rateKey);
}

