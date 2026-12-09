package com.company.inventory.inventory.infrastructure;

import com.company.inventory.inventory.domain.InventoryBatchEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface InventoryBatchRepository
        extends JpaRepository<InventoryBatchEntity, UUID>, JpaSpecificationExecutor<InventoryBatchEntity> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT b FROM InventoryBatchEntity b
            WHERE b.companyId = :companyId
              AND b.warehouseId = :warehouseId
              AND b.productVariantId = :variantId
            ORDER BY b.expiryDate ASC NULLS LAST, b.createdAt ASC, b.id ASC
            """)
    List<InventoryBatchEntity> findAllForUpdateOrderedByExpiry(
            @Param("companyId") UUID companyId,
            @Param("warehouseId") UUID warehouseId,
            @Param("variantId") UUID variantId
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT b FROM InventoryBatchEntity b
            WHERE b.id = :batchId
              AND b.companyId = :companyId
              AND b.warehouseId = :warehouseId
              AND b.productVariantId = :variantId
            """)
    Optional<InventoryBatchEntity> findByIdForUpdate(
            @Param("batchId") UUID batchId,
            @Param("companyId") UUID companyId,
            @Param("warehouseId") UUID warehouseId,
            @Param("variantId") UUID variantId
    );

    Optional<InventoryBatchEntity> findByIdAndCompanyId(UUID id, UUID companyId);

    Optional<InventoryBatchEntity> findByCompanyIdAndWarehouseIdAndProductVariantIdAndBatchNumberIgnoreCase(
            UUID companyId,
            UUID warehouseId,
            UUID productVariantId,
            String batchNumber
    );

    List<InventoryBatchEntity> findAllByCompanyIdAndWarehouseIdAndProductVariantId(
            UUID companyId,
            UUID warehouseId,
            UUID productVariantId
    );
}
