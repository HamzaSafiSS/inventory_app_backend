package com.company.inventory.common.infrastructure.idempotency;

import com.company.inventory.common.application.idempotency.IdempotencyMaintenancePort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

@Service
class JpaIdempotencyMaintenanceAdapter implements IdempotencyMaintenancePort {

    private final IdempotencyRecordRepository repository;

    JpaIdempotencyMaintenanceAdapter(IdempotencyRecordRepository repository) {
        this.repository = repository;
    }

    @Override
    @Transactional
    public long purgeExpiredRecords(Instant cutoff) {
        return repository.deleteByExpiresAtBefore(cutoff);
    }
}

