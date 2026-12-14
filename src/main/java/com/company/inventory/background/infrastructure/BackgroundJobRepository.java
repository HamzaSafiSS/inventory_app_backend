package com.company.inventory.background.infrastructure;

import com.company.inventory.background.domain.BackgroundJobStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface BackgroundJobRepository
        extends JpaRepository<BackgroundJobEntity, UUID>, JpaSpecificationExecutor<BackgroundJobEntity> {

    Optional<BackgroundJobEntity> findByIdAndCompanyId(UUID id, UUID companyId);

    Optional<BackgroundJobEntity> findByCompanyIdAndIdempotencyKey(UUID companyId, String idempotencyKey);

    Optional<BackgroundJobEntity> findByCompanyIdIsNullAndIdempotencyKey(String idempotencyKey);

    Page<BackgroundJobEntity> findAllByCompanyId(UUID companyId, Pageable pageable);

    Page<BackgroundJobEntity> findAllByCompanyIdAndStatus(UUID companyId, BackgroundJobStatus status, Pageable pageable);

    Page<BackgroundJobEntity> findAllByCompanyIdAndJobType(UUID companyId, String jobType, Pageable pageable);

    Page<BackgroundJobEntity> findAllByCompanyIdAndStatusAndJobType(
            UUID companyId,
            BackgroundJobStatus status,
            String jobType,
            Pageable pageable
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT j FROM BackgroundJobEntity j WHERE j.id = :id AND j.companyId = :companyId")
    Optional<BackgroundJobEntity> findByIdAndCompanyIdForUpdate(
            @Param("id") UUID id,
            @Param("companyId") UUID companyId
    );

    @Query(value = """
            UPDATE background_jobs
            SET status = CASE WHEN attempt_count >= max_attempts THEN 'FAILED' ELSE 'RETRY_PENDING' END,
                scheduled_at = :now,
                locked_at = NULL,
                locked_by = NULL,
                last_error = COALESCE(last_error, 'Worker lock expired before completion'),
                completed_at = CASE WHEN attempt_count >= max_attempts THEN :now ELSE completed_at END,
                updated_at = :now
            WHERE status = 'PROCESSING' AND locked_at < :staleBefore
            RETURNING id
            """, nativeQuery = true)
    List<UUID> recoverStaleJobs(@Param("staleBefore") Instant staleBefore, @Param("now") Instant now);

    @Query(value = """
            UPDATE background_jobs
            SET status = 'PROCESSING',
                locked_at = :now,
                locked_by = :workerId,
                started_at = COALESCE(started_at, :now),
                attempt_count = attempt_count + 1,
                updated_at = :now
            WHERE id IN (
                SELECT id FROM background_jobs
                WHERE status IN ('PENDING', 'SCHEDULED', 'RETRY_PENDING')
                  AND scheduled_at <= :now
                ORDER BY priority DESC, scheduled_at ASC
                LIMIT :limit
                FOR UPDATE SKIP LOCKED
            )
            RETURNING id
            """, nativeQuery = true)
    List<UUID> claimDueJobs(
            @Param("now") Instant now,
            @Param("workerId") String workerId,
            @Param("limit") int limit
    );

    @Query(value = """
            SELECT COUNT(*) FROM background_jobs
            WHERE status IN ('PENDING', 'SCHEDULED', 'RETRY_PENDING', 'PROCESSING')
            """, nativeQuery = true)
    long countOutstanding();

    long countByStatus(BackgroundJobStatus status);

    long countByCompanyIdAndStatus(UUID companyId, BackgroundJobStatus status);

    @Query("SELECT COALESCE(SUM(CASE WHEN j.attemptCount > 1 THEN j.attemptCount - 1 ELSE 0 END), 0) FROM BackgroundJobEntity j")
    long sumRetryAttempts();

    @Query("SELECT COALESCE(SUM(CASE WHEN j.attemptCount > 1 THEN j.attemptCount - 1 ELSE 0 END), 0) FROM BackgroundJobEntity j WHERE j.companyId = :companyId")
    long sumRetryAttemptsByCompanyId(@Param("companyId") UUID companyId);

    @Query("""
            SELECT MIN(j.scheduledAt) FROM BackgroundJobEntity j
            WHERE j.status IN (
                com.company.inventory.background.domain.BackgroundJobStatus.PENDING,
                com.company.inventory.background.domain.BackgroundJobStatus.SCHEDULED,
                com.company.inventory.background.domain.BackgroundJobStatus.RETRY_PENDING
            )
            """)
    Instant findOldestPendingScheduledAt();

    @Query("""
            SELECT MIN(j.scheduledAt) FROM BackgroundJobEntity j
            WHERE j.companyId = :companyId
              AND j.status IN (
                com.company.inventory.background.domain.BackgroundJobStatus.PENDING,
                com.company.inventory.background.domain.BackgroundJobStatus.SCHEDULED,
                com.company.inventory.background.domain.BackgroundJobStatus.RETRY_PENDING
            )
            """)
    Instant findOldestPendingScheduledAtByCompanyId(@Param("companyId") UUID companyId);

    @Query("""
            SELECT COUNT(j) FROM BackgroundJobEntity j
            WHERE j.status = com.company.inventory.background.domain.BackgroundJobStatus.PROCESSING
              AND j.lockedAt < :threshold
            """)
    long countLongRunningProcessing(@Param("threshold") Instant threshold);

    @Query("""
            SELECT COUNT(j) FROM BackgroundJobEntity j
            WHERE j.companyId = :companyId
              AND j.status = com.company.inventory.background.domain.BackgroundJobStatus.PROCESSING
              AND j.lockedAt < :threshold
            """)
    long countLongRunningProcessingByCompanyId(@Param("companyId") UUID companyId, @Param("threshold") Instant threshold);

    @Query("SELECT DISTINCT j.companyId FROM BackgroundJobEntity j WHERE j.companyId IS NOT NULL AND j.status IN :statuses")
    List<UUID> findDistinctCompanyIdsByStatusIn(@Param("statuses") List<BackgroundJobStatus> statuses);

    List<BackgroundJobEntity> findAllByStatusIn(List<BackgroundJobStatus> statuses);
}
