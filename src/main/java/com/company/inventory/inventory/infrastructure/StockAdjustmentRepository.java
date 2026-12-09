package com.company.inventory.inventory.infrastructure;

import com.company.inventory.inventory.domain.StockAdjustmentEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.UUID;

interface StockAdjustmentRepository
        extends JpaRepository<StockAdjustmentEntity, UUID>, JpaSpecificationExecutor<StockAdjustmentEntity> {
}

