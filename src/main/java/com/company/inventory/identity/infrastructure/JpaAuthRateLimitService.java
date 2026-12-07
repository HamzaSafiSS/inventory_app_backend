package com.company.inventory.identity.infrastructure;

import com.company.inventory.common.exception.RateLimitExceededException;
import com.company.inventory.identity.application.AuthRateLimitPort;
import com.company.inventory.identity.domain.AuthRateLimitEntity;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

/**
 * PostgreSQL-backed rate limiter persisting attempt counters in {@code REQUIRES_NEW}
 * transactions so limit increments commit even when {@link RateLimitExceededException} is thrown.
 */
@Service
class JpaAuthRateLimitService implements AuthRateLimitPort {

    private final AuthRateLimitRepository repository;

    JpaAuthRateLimitService(AuthRateLimitRepository repository) {
        this.repository = repository;
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW, noRollbackFor = RateLimitExceededException.class)
    public void checkAndIncrement(String rateKey, int maxAttempts, long windowSeconds) {
        Instant now = Instant.now();
        AuthRateLimitEntity entry = repository.findByRateKeyForUpdate(rateKey).orElse(null);
        if (entry == null) {
            try {
                entry = repository.saveAndFlush(new AuthRateLimitEntity(rateKey, now));
            } catch (DataIntegrityViolationException ex) {
                entry = repository.findByRateKeyForUpdate(rateKey).orElseThrow(() -> ex);
            }
        }

        if (entry.isBlocked(now)) {
            throw new RateLimitExceededException("Too many authentication attempts. Please try again later.");
        }

        entry.increment(now, windowSeconds, maxAttempts);
        repository.saveAndFlush(entry);

        if (entry.isBlocked(now)) {
            throw new RateLimitExceededException("Too many authentication attempts. Please try again later.");
        }
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void reset(String rateKey) {
        repository.findByRateKeyForUpdate(rateKey).ifPresent(entry -> {
            entry.resetWindow(Instant.now());
            repository.save(entry);
        });
    }
}

