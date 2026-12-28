package com.company.inventory.costing.infrastructure;

import com.company.inventory.costing.domain.CostLayerStatus;
import com.company.inventory.costing.domain.FifoCostLayerEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface FifoCostLayerRepository
        extends JpaRepository<FifoCostLayerEntity, UUID>, JpaSpecificationExecutor<FifoCostLayerEntity> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT l FROM FifoCostLayerEntity l
            WHERE l.companyId = :companyId
              AND l.warehouseId = :warehouseId
              AND l.productVariantId = :variantId
              AND l.status = :status
              AND l.remainingQuantity > 0
            ORDER BY l.receivedAt ASC, l.acquiredAt ASC, l.createdAt ASC, l.id ASC
            """)
    List<FifoCostLayerEntity> findActiveLayersForFifoUpdate(
            @Param("companyId") UUID companyId,
            @Param("warehouseId") UUID warehouseId,
            @Param("variantId") UUID variantId,
            @Param("status") CostLayerStatus status
    );

    Optional<FifoCostLayerEntity> findTopByCompanyIdAndWarehouseIdAndProductVariantIdAndStatusInOrderByReceivedAtDescCreatedAtDesc(
            UUID companyId,
            UUID warehouseId,
            UUID productVariantId,
            Collection<CostLayerStatus> statuses
    );
}

