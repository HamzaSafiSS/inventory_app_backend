package com.company.inventory.background.infrastructure;

import com.company.inventory.background.domain.OutboxEventStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

interface OutboxEventRepository
        extends JpaRepository<OutboxEventEntity, UUID>, JpaSpecificationExecutor<OutboxEventEntity> {

    @Query(value = """
            UPDATE outbox_events
            SET status = CASE WHEN attempt_count >= :maxAttempts THEN 'FAILED' ELSE 'PENDING' END,
                next_attempt_at = :now,
                locked_at = NULL,
                locked_by = NULL,
                last_error = COALESCE(last_error, 'Worker lock expired before completion'),
                processed_at = CASE WHEN attempt_count >= :maxAttempts THEN :now ELSE processed_at END,
                updated_at = :now
            WHERE status = 'PROCESSING' AND locked_at < :staleBefore
            RETURNING id
            """, nativeQuery = true)
    List<UUID> recoverStaleEvents(
            @Param("staleBefore") Instant staleBefore,
            @Param("now") Instant now,
            @Param("maxAttempts") int maxAttempts
    );

    @Query(value = """
            UPDATE outbox_events
            SET status = 'PROCESSING',
                locked_at = :now,
                locked_by = :workerId,
                attempt_count = attempt_count + 1,
                updated_at = :now
            WHERE id IN (
                SELECT id FROM outbox_events
                WHERE status = 'PENDING' AND next_attempt_at <= :now
                ORDER BY next_attempt_at ASC
                LIMIT :limit
                FOR UPDATE SKIP LOCKED
            )
            RETURNING id
            """, nativeQuery = true)
    List<UUID> claimDueEvents(
            @Param("now") Instant now,
            @Param("workerId") String workerId,
            @Param("limit") int limit
    );

    List<OutboxEventEntity> findAllByStatusIn(List<OutboxEventStatus> statuses);

    long countByStatus(OutboxEventStatus status);

    long countByCompanyIdAndStatus(UUID companyId, OutboxEventStatus status);

    @Query("SELECT MIN(e.createdAt) FROM OutboxEventEntity e WHERE e.status = com.company.inventory.background.domain.OutboxEventStatus.PENDING")
    Instant findOldestPendingCreatedAt();

    @Query("SELECT MIN(e.createdAt) FROM OutboxEventEntity e WHERE e.companyId = :companyId AND e.status = com.company.inventory.background.domain.OutboxEventStatus.PENDING")
    Instant findOldestPendingCreatedAtByCompanyId(@Param("companyId") UUID companyId);

    @Query("""
            SELECT COUNT(e) FROM OutboxEventEntity e
            WHERE e.status = com.company.inventory.background.domain.OutboxEventStatus.PROCESSING
              AND e.lockedAt < :staleBefore
            """)
    long countStuckProcessing(@Param("staleBefore") Instant staleBefore);

    @Query("""
            SELECT COUNT(e) FROM OutboxEventEntity e
            WHERE e.companyId = :companyId
              AND e.status = com.company.inventory.background.domain.OutboxEventStatus.PROCESSING
              AND e.lockedAt < :staleBefore
            """)
    long countStuckProcessingByCompanyId(@Param("companyId") UUID companyId, @Param("staleBefore") Instant staleBefore);

    @Query("SELECT DISTINCT e.companyId FROM OutboxEventEntity e WHERE e.companyId IS NOT NULL AND e.status = :status")
    List<UUID> findDistinctCompanyIdsByStatus(@Param("status") OutboxEventStatus status);
}
