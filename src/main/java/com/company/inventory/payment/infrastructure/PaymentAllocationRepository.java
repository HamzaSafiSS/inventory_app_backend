package com.company.inventory.payment.infrastructure;

import com.company.inventory.payment.domain.PaymentAllocationEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

interface PaymentAllocationRepository extends JpaRepository<PaymentAllocationEntity, UUID> {

    List<PaymentAllocationEntity> findAllByCompanyIdAndPaymentIdOrderByAllocatedAtAsc(
            UUID companyId,
            UUID paymentId
    );

    List<PaymentAllocationEntity> findAllByCompanyIdAndSalesOrderIdOrderByAllocatedAtAsc(
            UUID companyId,
            UUID salesOrderId
    );
}

