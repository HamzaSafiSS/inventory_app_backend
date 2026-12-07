package com.company.inventory.common.infrastructure.idempotency;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

interface IdempotencyRecordRepository extends JpaRepository<IdempotencyRecordEntity, UUID> {

    Optional<IdempotencyRecordEntity> findByScopeKeyAndOperationKeyAndIdempotencyKey(
            String scopeKey,
            String operationKey,
            String idempotencyKey
    );

    long deleteByExpiresAtBefore(Instant cutoff);
}

