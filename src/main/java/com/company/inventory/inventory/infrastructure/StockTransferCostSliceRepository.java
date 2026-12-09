package com.company.inventory.inventory.infrastructure;

import com.company.inventory.inventory.domain.StockTransferCostSliceEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

interface StockTransferCostSliceRepository extends JpaRepository<StockTransferCostSliceEntity, UUID> {

    List<StockTransferCostSliceEntity> findAllByCompanyIdAndTransferItemIdOrderBySequenceOrderAsc(
            UUID companyId,
            UUID transferItemId
    );
}

