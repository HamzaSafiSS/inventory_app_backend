package com.company.inventory.inventory.infrastructure;

import com.company.inventory.inventory.domain.InventoryMovementEntity;
import com.company.inventory.inventory.domain.MovementType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.List;
import java.util.UUID;

interface InventoryMovementRepository
        extends JpaRepository<InventoryMovementEntity, UUID>, JpaSpecificationExecutor<InventoryMovementEntity> {

    List<InventoryMovementEntity> findAllByCompanyIdAndWarehouseIdAndProductVariantIdAndMovementTypeAndReferenceTypeAndReferenceId(
            UUID companyId,
            UUID warehouseId,
            UUID productVariantId,
            MovementType movementType,
            String referenceType,
            UUID referenceId
    );
}

