package com.company.inventory.returns.infrastructure;

import com.company.inventory.returns.domain.ReturnRequestEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

interface ReturnRequestRepository
        extends JpaRepository<ReturnRequestEntity, UUID>, JpaSpecificationExecutor<ReturnRequestEntity> {

    boolean existsByCompanyIdAndReturnNumberIgnoreCase(UUID companyId, String returnNumber);

    Optional<ReturnRequestEntity> findByIdAndCompanyId(UUID id, UUID companyId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM ReturnRequestEntity r WHERE r.id = :id AND r.companyId = :companyId")
    Optional<ReturnRequestEntity> findByIdAndCompanyIdForUpdate(
            @Param("id") UUID id,
            @Param("companyId") UUID companyId
    );
}
