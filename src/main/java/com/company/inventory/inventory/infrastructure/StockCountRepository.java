package com.company.inventory.inventory.infrastructure;

import com.company.inventory.inventory.domain.StockCountEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

interface StockCountRepository
        extends JpaRepository<StockCountEntity, UUID>, JpaSpecificationExecutor<StockCountEntity> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM StockCountEntity c WHERE c.id = :id AND c.companyId = :companyId")
    Optional<StockCountEntity> findByIdAndCompanyIdForUpdate(
            @Param("id") UUID id,
            @Param("companyId") UUID companyId
    );

    Optional<StockCountEntity> findByIdAndCompanyId(UUID id, UUID companyId);

    boolean existsByCompanyIdAndCountNumberIgnoreCase(UUID companyId, String countNumber);
}

