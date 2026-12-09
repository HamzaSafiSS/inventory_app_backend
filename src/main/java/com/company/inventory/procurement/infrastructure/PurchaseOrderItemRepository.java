package com.company.inventory.procurement.infrastructure;

import com.company.inventory.procurement.domain.PurchaseOrderItemEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

interface PurchaseOrderItemRepository extends JpaRepository<PurchaseOrderItemEntity, UUID> {

    List<PurchaseOrderItemEntity> findAllByCompanyIdAndPurchaseOrderIdOrderByCreatedAtAsc(
            UUID companyId,
            UUID purchaseOrderId
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT i FROM PurchaseOrderItemEntity i
            WHERE i.companyId = :companyId AND i.purchaseOrderId = :purchaseOrderId
            ORDER BY i.createdAt ASC
            """)
    List<PurchaseOrderItemEntity> findAllByCompanyIdAndPurchaseOrderIdForUpdate(
            @Param("companyId") UUID companyId,
            @Param("purchaseOrderId") UUID purchaseOrderId
    );

    void deleteAllByCompanyIdAndPurchaseOrderId(UUID companyId, UUID purchaseOrderId);
}

