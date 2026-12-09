package com.company.inventory.inventory.infrastructure;

import com.company.inventory.inventory.domain.StockTransferItemEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

interface StockTransferItemRepository extends JpaRepository<StockTransferItemEntity, UUID> {

    List<StockTransferItemEntity> findAllByCompanyIdAndTransferIdOrderByCreatedAtAsc(
            UUID companyId,
            UUID transferId
    );
}

