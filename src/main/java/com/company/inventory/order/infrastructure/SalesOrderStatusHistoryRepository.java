package com.company.inventory.order.infrastructure;

import com.company.inventory.order.domain.SalesOrderStatusHistoryEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

interface SalesOrderStatusHistoryRepository extends JpaRepository<SalesOrderStatusHistoryEntity, UUID> {

    List<SalesOrderStatusHistoryEntity> findAllByCompanyIdAndSalesOrderIdOrderByOccurredAtAsc(
            UUID companyId,
            UUID salesOrderId
    );
}

