package com.company.inventory.inventory.infrastructure;

import com.company.inventory.inventory.domain.StockCountItemEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

interface StockCountItemRepository extends JpaRepository<StockCountItemEntity, UUID> {

    List<StockCountItemEntity> findAllByCompanyIdAndStockCountIdOrderByCreatedAtAsc(
            UUID companyId,
            UUID stockCountId
    );
}

