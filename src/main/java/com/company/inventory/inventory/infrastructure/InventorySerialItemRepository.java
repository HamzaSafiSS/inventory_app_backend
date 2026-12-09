package com.company.inventory.inventory.infrastructure;

import com.company.inventory.inventory.domain.InventorySerialItemEntity;
import com.company.inventory.inventory.domain.SerialItemStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

interface InventorySerialItemRepository
        extends JpaRepository<InventorySerialItemEntity, UUID>, JpaSpecificationExecutor<InventorySerialItemEntity> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT s FROM InventorySerialItemEntity s
            WHERE s.companyId = :companyId
              AND s.productVariantId = :variantId
              AND s.serialNumber IN :serialNumbers
            ORDER BY s.serialNumber ASC
            """)
    List<InventorySerialItemEntity> findBySerialNumbersForUpdate(
            @Param("companyId") UUID companyId,
            @Param("variantId") UUID variantId,
            @Param("serialNumbers") Collection<String> serialNumbers
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT s FROM InventorySerialItemEntity s
            WHERE s.companyId = :companyId
              AND s.reservationId = :reservationId
            """)
    List<InventorySerialItemEntity> findByReservationIdForUpdate(
            @Param("companyId") UUID companyId,
            @Param("reservationId") UUID reservationId
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT s FROM InventorySerialItemEntity s
            WHERE s.companyId = :companyId
              AND s.transferId = :transferId
              AND s.productVariantId = :variantId
            """)
    List<InventorySerialItemEntity> findByTransferIdAndVariantForUpdate(
            @Param("companyId") UUID companyId,
            @Param("transferId") UUID transferId,
            @Param("variantId") UUID variantId
    );

    boolean existsByCompanyIdAndProductVariantIdAndSerialNumberIn(
            UUID companyId,
            UUID productVariantId,
            Collection<String> serialNumbers
    );

    List<InventorySerialItemEntity> findAllByCompanyIdAndWarehouseIdAndProductVariantIdAndStatus(
            UUID companyId,
            UUID warehouseId,
            UUID productVariantId,
            SerialItemStatus status
    );
}

