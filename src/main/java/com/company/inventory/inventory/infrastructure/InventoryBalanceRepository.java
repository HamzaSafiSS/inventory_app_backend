package com.company.inventory.inventory.infrastructure;

import com.company.inventory.inventory.domain.InventoryBalanceEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface InventoryBalanceRepository
        extends JpaRepository<InventoryBalanceEntity, UUID>, JpaSpecificationExecutor<InventoryBalanceEntity> {

    @Modifying
    @Query(value = """
            INSERT INTO inventory_balances (
                id, company_id, warehouse_id, product_variant_id,
                on_hand_quantity, reserved_quantity, damaged_quantity, quarantined_quantity, in_transit_quantity,
                created_at, updated_at, version
            )
            VALUES (
                :id, :companyId, :warehouseId, :variantId,
                0, 0, 0, 0, 0,
                CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0
            )
            ON CONFLICT (company_id, warehouse_id, product_variant_id) DO NOTHING
            """, nativeQuery = true)
    void insertIfAbsent(
            @Param("id") UUID id,
            @Param("companyId") UUID companyId,
            @Param("warehouseId") UUID warehouseId,
            @Param("variantId") UUID variantId
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT b FROM InventoryBalanceEntity b
            WHERE b.companyId = :companyId
              AND b.warehouseId = :warehouseId
              AND b.productVariantId = :variantId
            """)
    Optional<InventoryBalanceEntity> findForUpdate(
            @Param("companyId") UUID companyId,
            @Param("warehouseId") UUID warehouseId,
            @Param("variantId") UUID variantId
    );

    Optional<InventoryBalanceEntity> findByCompanyIdAndWarehouseIdAndProductVariantId(
            UUID companyId,
            UUID warehouseId,
            UUID productVariantId
    );

    List<InventoryBalanceEntity> findAllByCompanyIdAndWarehouseIdOrderByProductVariantIdAsc(
            UUID companyId,
            UUID warehouseId
    );

    List<InventoryBalanceEntity> findAllByCompanyIdAndProductVariantIdOrderByWarehouseIdAsc(
            UUID companyId,
            UUID productVariantId
    );
}

