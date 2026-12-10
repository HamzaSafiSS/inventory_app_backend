package com.company.inventory.order.infrastructure;

import com.company.inventory.common.exception.ResourceNotFoundException;
import com.company.inventory.order.application.OrderPaymentPort;
import com.company.inventory.order.domain.SalesOrderEntity;
import com.company.inventory.tenant.application.TenantContextPort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.UUID;

@Service
class JpaOrderPaymentAdapter implements OrderPaymentPort {

    private final SalesOrderRepository orderRepository;
    private final TenantContextPort tenantContextPort;

    JpaOrderPaymentAdapter(
            SalesOrderRepository orderRepository,
            TenantContextPort tenantContextPort
    ) {
        this.orderRepository = orderRepository;
        this.tenantContextPort = tenantContextPort;
    }

    @Override
    @Transactional
    public OrderPaymentSummary requireOrderForPaymentAllocation(UUID companyId, UUID orderId) {
        tenantContextPort.applyTransactionTenantContext(companyId);
        SalesOrderEntity order = orderRepository.findByIdAndCompanyIdForUpdate(orderId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("SalesOrder", orderId));
        return toSummary(order);
    }

    @Override
    @Transactional
    public OrderPaymentSummary applyPaymentAllocation(UUID companyId, UUID orderId, BigDecimal allocatedAmount) {
        tenantContextPort.applyTransactionTenantContext(companyId);
        SalesOrderEntity order = orderRepository.findByIdAndCompanyIdForUpdate(orderId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("SalesOrder", orderId));
        order.applyPaymentAllocation(allocatedAmount);
        SalesOrderEntity saved = orderRepository.save(order);
        return toSummary(saved);
    }

    private OrderPaymentSummary toSummary(SalesOrderEntity order) {
        return new OrderPaymentSummary(
                order.getId(),
                order.getCompanyId(),
                order.getCustomerId(),
                order.getOrderNumber(),
                order.getCurrency(),
                order.getTotalPayableAmount(),
                order.getPaidAmount(),
                order.getOutstandingBalance(),
                order.getStatus().name()
        );
    }
}

