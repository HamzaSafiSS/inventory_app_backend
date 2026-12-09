package com.company.inventory.procurement.infrastructure;

import com.company.inventory.procurement.domain.GoodsReceiptEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface GoodsReceiptRepository
        extends JpaRepository<GoodsReceiptEntity, UUID>, JpaSpecificationExecutor<GoodsReceiptEntity> {

    boolean existsByCompanyIdAndReceiptNumberIgnoreCase(UUID companyId, String receiptNumber);

    Optional<GoodsReceiptEntity> findByIdAndCompanyId(UUID id, UUID companyId);

    List<GoodsReceiptEntity> findAllByCompanyIdAndPurchaseOrderIdOrderByReceivedAtDesc(
            UUID companyId,
            UUID purchaseOrderId
    );
}

