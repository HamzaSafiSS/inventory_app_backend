package com.company.inventory.costing.infrastructure;

import com.company.inventory.costing.domain.CostTransactionEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.UUID;

interface CostTransactionRepository
        extends JpaRepository<CostTransactionEntity, UUID>, JpaSpecificationExecutor<CostTransactionEntity> {
}

