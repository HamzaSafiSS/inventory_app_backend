package com.company.inventory.procurement.infrastructure;

import com.company.inventory.procurement.domain.PurchaseRequestEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

interface PurchaseRequestRepository
        extends JpaRepository<PurchaseRequestEntity, UUID>, JpaSpecificationExecutor<PurchaseRequestEntity> {

    boolean existsByCompanyIdAndRequestNumberIgnoreCase(UUID companyId, String requestNumber);

    Optional<PurchaseRequestEntity> findByIdAndCompanyId(UUID id, UUID companyId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT pr FROM PurchaseRequestEntity pr WHERE pr.id = :id AND pr.companyId = :companyId")
    Optional<PurchaseRequestEntity> findByIdAndCompanyIdForUpdate(
            @Param("id") UUID id,
            @Param("companyId") UUID companyId
    );
}

