package com.company.inventory.inventory.infrastructure;

import com.company.inventory.inventory.domain.InventoryMovementEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.UUID;

interface InventoryMovementRepository
        extends JpaRepository<InventoryMovementEntity, UUID>, JpaSpecificationExecutor<InventoryMovementEntity> {
}

