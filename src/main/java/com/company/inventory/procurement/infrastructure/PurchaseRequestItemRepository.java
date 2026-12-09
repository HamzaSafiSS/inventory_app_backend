package com.company.inventory.procurement.infrastructure;

import com.company.inventory.procurement.domain.PurchaseRequestItemEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

interface PurchaseRequestItemRepository extends JpaRepository<PurchaseRequestItemEntity, UUID> {

    List<PurchaseRequestItemEntity> findAllByCompanyIdAndPurchaseRequestIdOrderByCreatedAtAsc(
            UUID companyId,
            UUID purchaseRequestId
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT i FROM PurchaseRequestItemEntity i
            WHERE i.companyId = :companyId AND i.purchaseRequestId = :requestId
            ORDER BY i.createdAt ASC
            """)
    List<PurchaseRequestItemEntity> findAllByCompanyIdAndPurchaseRequestIdForUpdate(
            @Param("companyId") UUID companyId,
            @Param("requestId") UUID requestId
    );
}

