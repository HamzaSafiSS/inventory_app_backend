package com.company.inventory.order.infrastructure;

import com.company.inventory.common.exception.BusinessRuleException;
import com.company.inventory.common.exception.ResourceNotFoundException;
import com.company.inventory.order.application.OrderReturnsPort;
import com.company.inventory.order.domain.SalesOrderEntity;
import com.company.inventory.order.domain.SalesOrderItemEntity;
import com.company.inventory.tenant.application.TenantContextPort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
class JpaOrderReturnsAdapter implements OrderReturnsPort {

    private final SalesOrderRepository orderRepository;
    private final SalesOrderItemRepository itemRepository;
    private final TenantContextPort tenantContextPort;

    JpaOrderReturnsAdapter(
            SalesOrderRepository orderRepository,
            SalesOrderItemRepository itemRepository,
            TenantContextPort tenantContextPort
    ) {
        this.orderRepository = orderRepository;
        this.itemRepository = itemRepository;
        this.tenantContextPort = tenantContextPort;
    }

    @Override
    @Transactional(readOnly = true)
    public OrderForReturnView requireOrderForReturn(UUID companyId, UUID orderId) {
        tenantContextPort.applyTransactionTenantContext(companyId);
        SalesOrderEntity order = orderRepository.findByIdAndCompanyId(orderId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("SalesOrder", orderId));
        List<SalesOrderItemEntity> items = itemRepository
                .findAllByCompanyIdAndSalesOrderIdOrderByCreatedAtAsc(companyId, orderId);
        return new OrderForReturnView(
                order.getId(),
                order.getCompanyId(),
                order.getOrderNumber(),
                order.getStatus().name(),
                order.getCustomerId(),
                order.getCustomerNameSnapshot(),
                order.getCurrency(),
                items.stream().map(this::toView).toList()
        );
    }

    @Override
    @Transactional
    public void applyReturnProgress(
            UUID companyId,
            UUID orderId,
            Map<UUID, BigDecimal> returnedByOrderItemId,
            String reason,
            UUID actorUserId,
            String actorType,
            Instant now
    ) {
        tenantContextPort.applyTransactionTenantContext(companyId);
        SalesOrderEntity order = orderRepository.findByIdAndCompanyIdForUpdate(orderId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("SalesOrder", orderId));
        List<SalesOrderItemEntity> items = itemRepository
                .findAllByCompanyIdAndSalesOrderIdOrderByCreatedAtAsc(companyId, orderId);
        Map<UUID, SalesOrderItemEntity> byId = items.stream()
                .collect(Collectors.toMap(SalesOrderItemEntity::getId, Function.identity()));

        for (Map.Entry<UUID, BigDecimal> entry : returnedByOrderItemId.entrySet()) {
            SalesOrderItemEntity item = byId.get(entry.getKey());
            if (item == null) {
                throw new BusinessRuleException(
                        "ORDER_ITEM_NOT_FOUND",
                        "Order item " + entry.getKey() + " does not belong to order " + orderId
                );
            }
            item.applyReturned(entry.getValue());
            itemRepository.save(item);
        }
        // Order status is intentionally unchanged: returns are tracked per item and the
        // approved workflow defines no returned order status.
        orderRepository.save(order);
    }

    private OrderReturnItemView toView(SalesOrderItemEntity item) {
        return new OrderReturnItemView(
                item.getId(),
                item.getProductVariantId(),
                item.getWarehouseId(),
                item.getSkuSnapshot(),
                item.getProductNameSnapshot(),
                item.getVariantNameSnapshot(),
                item.getOrderedQuantity(),
                item.getDispatchedQuantity(),
                item.getDeliveredQuantity(),
                item.getReturnedQuantity(),
                item.getUnitPrice(),
                item.getLineNetAmount()
        );
    }
}
