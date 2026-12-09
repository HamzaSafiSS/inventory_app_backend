package com.company.inventory.procurement.infrastructure;

import com.company.inventory.procurement.domain.GoodsReceiptItemEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

interface GoodsReceiptItemRepository extends JpaRepository<GoodsReceiptItemEntity, UUID> {

    List<GoodsReceiptItemEntity> findAllByCompanyIdAndGoodsReceiptIdOrderByCreatedAtAsc(
            UUID companyId,
            UUID goodsReceiptId
    );

    List<GoodsReceiptItemEntity> findAllByCompanyIdAndGoodsReceiptIdInOrderByCreatedAtAsc(
            UUID companyId,
            List<UUID> goodsReceiptIds
    );
}

