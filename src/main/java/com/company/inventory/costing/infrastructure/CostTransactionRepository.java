package com.company.inventory.costing.infrastructure;

import com.company.inventory.costing.domain.CostTransactionEntity;
import com.company.inventory.costing.domain.CostTransactionType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.List;
import java.util.UUID;

interface CostTransactionRepository
        extends JpaRepository<CostTransactionEntity, UUID>, JpaSpecificationExecutor<CostTransactionEntity> {

    List<CostTransactionEntity> findAllByCompanyIdAndWarehouseIdAndProductVariantIdAndReferenceTypeAndReferenceIdAndTransactionType(
            UUID companyId,
            UUID warehouseId,
            UUID productVariantId,
            String referenceType,
            UUID referenceId,
            CostTransactionType transactionType
    );
}

