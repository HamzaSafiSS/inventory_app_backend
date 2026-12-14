package com.company.inventory.order.infrastructure;

import com.company.inventory.order.application.OrderNotificationPort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;

/**
 * Resolves order customers for notification routing under the caller's validated tenant context.
 */
@Service
class JpaOrderNotificationAdapter implements OrderNotificationPort {

    private final SalesOrderRepository salesOrderRepository;

    JpaOrderNotificationAdapter(SalesOrderRepository salesOrderRepository) {
        this.salesOrderRepository = salesOrderRepository;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<UUID> findCustomerId(UUID companyId, UUID salesOrderId) {
        return salesOrderRepository.findByIdAndCompanyId(salesOrderId, companyId)
                .map(order -> order.getCustomerId());
    }
}
