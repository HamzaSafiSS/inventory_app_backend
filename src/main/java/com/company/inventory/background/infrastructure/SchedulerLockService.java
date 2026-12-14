package com.company.inventory.background.infrastructure;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;

/**
 * Coordinates recurring background ticks across multiple application instances using PostgreSQL
 * atomic upsert leases in {@code scheduler_locks}.
 */
@Service
class SchedulerLockService {

    private final JdbcTemplate jdbcTemplate;

    SchedulerLockService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Transactional
    public boolean tryAcquire(String lockName, String workerId, Instant now, Duration leaseDuration) {
        Instant lockedUntil = now.plus(leaseDuration);
        int updated = jdbcTemplate.update(
                """
                INSERT INTO scheduler_locks (lock_name, locked_until, locked_by, last_executed_at)
                VALUES (?, ?, ?, ?)
                ON CONFLICT (lock_name) DO UPDATE
                SET locked_until = EXCLUDED.locked_until,
                    locked_by = EXCLUDED.locked_by,
                    last_executed_at = EXCLUDED.last_executed_at
                WHERE scheduler_locks.locked_until <= ?
                """,
                lockName,
                Timestamp.from(lockedUntil),
                workerId,
                Timestamp.from(now),
                Timestamp.from(now)
        );
        return updated > 0;
    }
}

