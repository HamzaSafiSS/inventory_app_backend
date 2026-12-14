package com.company.inventory.background.infrastructure;

import com.company.inventory.background.domain.BackgroundJobExecutionOutcome;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

interface BackgroundJobExecutionRepository extends JpaRepository<BackgroundJobExecutionEntity, UUID> {

    List<BackgroundJobExecutionEntity> findAllByCompanyIdAndJobIdOrderByAttemptNumberAsc(
            UUID companyId,
            UUID jobId
    );

    List<BackgroundJobExecutionEntity> findAllByJobIdOrderByAttemptNumberAsc(UUID jobId);

    boolean existsByJobIdAndAttemptNumber(UUID jobId, int attemptNumber);

    long countByCompanyIdAndJobIdAndOutcome(UUID companyId, UUID jobId, BackgroundJobExecutionOutcome outcome);
}
