package com.company.inventory.returns.infrastructure;

import com.company.inventory.returns.domain.ReturnItemEntity;
import com.company.inventory.returns.domain.ReturnStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface ReturnItemRepository extends JpaRepository<ReturnItemEntity, UUID> {

    List<ReturnItemEntity> findAllByCompanyIdAndReturnRequestIdOrderByCreatedAtAsc(
            UUID companyId,
            UUID returnRequestId
    );

    List<ReturnItemEntity> findAllByCompanyIdAndSalesOrderItemIdAndReturnRequestIdNot(
            UUID companyId,
            UUID salesOrderItemId,
            UUID excludedReturnRequestId
    );

    Optional<ReturnItemEntity> findByIdAndCompanyId(UUID id, UUID companyId);

    @Query("""
            SELECT COALESCE(SUM(i.requestedQuantity - i.receivedQuantity), 0)
            FROM ReturnItemEntity i, ReturnRequestEntity r
            WHERE i.returnRequestId = r.id
              AND i.companyId = :companyId
              AND i.salesOrderItemId = :salesOrderItemId
              AND r.returnStatus IN :statuses
            """)
    BigDecimal sumOpenRequestedQuantity(
            @Param("companyId") UUID companyId,
            @Param("salesOrderItemId") UUID salesOrderItemId,
            @Param("statuses") Collection<ReturnStatus> statuses
    );
}
