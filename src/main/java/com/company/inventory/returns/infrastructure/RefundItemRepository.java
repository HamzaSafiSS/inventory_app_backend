package com.company.inventory.returns.infrastructure;

import com.company.inventory.returns.domain.RefundItemEntity;
import com.company.inventory.returns.domain.RefundStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

interface RefundItemRepository extends JpaRepository<RefundItemEntity, UUID> {

    List<RefundItemEntity> findAllByCompanyIdAndRefundIdOrderByCreatedAtAsc(UUID companyId, UUID refundId);

    @Query("""
            SELECT COALESCE(SUM(i.quantity), 0)
            FROM RefundItemEntity i, RefundEntity r
            WHERE i.refundId = r.id
              AND i.companyId = :companyId
              AND i.returnItemId = :returnItemId
              AND r.refundStatus <> :excludedStatus
            """)
    BigDecimal sumRefundedQuantity(
            @Param("companyId") UUID companyId,
            @Param("returnItemId") UUID returnItemId,
            @Param("excludedStatus") RefundStatus excludedStatus
    );
}
