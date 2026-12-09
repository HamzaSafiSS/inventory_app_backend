package com.company.inventory.inventory.infrastructure;

import com.company.inventory.inventory.domain.StockTransferEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

interface StockTransferRepository
        extends JpaRepository<StockTransferEntity, UUID>, JpaSpecificationExecutor<StockTransferEntity> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT t FROM StockTransferEntity t WHERE t.id = :id AND t.companyId = :companyId")
    Optional<StockTransferEntity> findByIdAndCompanyIdForUpdate(
            @Param("id") UUID id,
            @Param("companyId") UUID companyId
    );

    Optional<StockTransferEntity> findByIdAndCompanyId(UUID id, UUID companyId);

    boolean existsByCompanyIdAndTransferNumberIgnoreCase(UUID companyId, String transferNumber);
}

