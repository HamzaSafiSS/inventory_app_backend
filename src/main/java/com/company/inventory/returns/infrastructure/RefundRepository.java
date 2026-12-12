package com.company.inventory.returns.infrastructure;

import com.company.inventory.returns.domain.RefundEntity;
import com.company.inventory.returns.domain.RefundStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface RefundRepository
        extends JpaRepository<RefundEntity, UUID>, JpaSpecificationExecutor<RefundEntity> {

    boolean existsByCompanyIdAndRefundReferenceIgnoreCase(UUID companyId, String refundReference);

    Optional<RefundEntity> findByIdAndCompanyId(UUID id, UUID companyId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM RefundEntity r WHERE r.id = :id AND r.companyId = :companyId")
    Optional<RefundEntity> findByIdAndCompanyIdForUpdate(
            @Param("id") UUID id,
            @Param("companyId") UUID companyId
    );

    List<RefundEntity> findAllByCompanyIdAndReturnRequestIdOrderByCreatedAtAsc(
            UUID companyId,
            UUID returnRequestId
    );

    List<RefundEntity> findAllByCompanyIdAndSalesOrderIdOrderByCreatedAtAsc(
            UUID companyId,
            UUID salesOrderId
    );

    @Query("""
            SELECT COALESCE(SUM(r.refundAmount), 0)
            FROM RefundEntity r
            WHERE r.companyId = :companyId
              AND r.salesOrderId = :salesOrderId
              AND r.refundStatus IN :statuses
            """)
    BigDecimal sumCommittedRefundAmount(
            @Param("companyId") UUID companyId,
            @Param("salesOrderId") UUID salesOrderId,
            @Param("statuses") Collection<RefundStatus> statuses
    );
}
