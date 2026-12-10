package com.company.inventory.order.infrastructure;

import com.company.inventory.order.domain.SalesOrderItemEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

interface SalesOrderItemRepository extends JpaRepository<SalesOrderItemEntity, UUID> {

    List<SalesOrderItemEntity> findAllByCompanyIdAndSalesOrderIdOrderByCreatedAtAsc(
            UUID companyId,
            UUID salesOrderId
    );
}

