package com.company.inventory.order.infrastructure;

import com.company.inventory.common.exception.BusinessRuleException;
import com.company.inventory.common.exception.ResourceNotFoundException;
import com.company.inventory.order.application.OrderFulfillmentPort;
import com.company.inventory.order.domain.OrderStatus;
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
class JpaOrderFulfillmentAdapter implements OrderFulfillmentPort {

    private final SalesOrderRepository orderRepository;
    private final SalesOrderItemRepository itemRepository;
    private final OrderSupportHelper helper;
    private final TenantContextPort tenantContextPort;

    JpaOrderFulfillmentAdapter(
            SalesOrderRepository orderRepository,
            SalesOrderItemRepository itemRepository,
            OrderSupportHelper helper,
            TenantContextPort tenantContextPort
    ) {
        this.orderRepository = orderRepository;
        this.itemRepository = itemRepository;
        this.helper = helper;
        this.tenantContextPort = tenantContextPort;
    }

    @Override
    @Transactional(readOnly = true)
    public OrderForFulfillmentView requireOrderForFulfillment(UUID companyId, UUID orderId) {
        tenantContextPort.applyTransactionTenantContext(companyId);
        SalesOrderEntity order = orderRepository.findByIdAndCompanyId(orderId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("SalesOrder", orderId));
        List<SalesOrderItemEntity> items = itemRepository
                .findAllByCompanyIdAndSalesOrderIdOrderByCreatedAtAsc(companyId, orderId);
        return toView(order, items);
    }

    @Override
    @Transactional
    public void markOrderProcessing(
            UUID companyId,
            UUID orderId,
            String reason,
            UUID actorUserId,
            String actorType,
            Instant now
    ) {
        tenantContextPort.applyTransactionTenantContext(companyId);
        SalesOrderEntity order = orderRepository.findByIdAndCompanyIdForUpdate(orderId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("SalesOrder", orderId));
        OrderStatus previous = order.getStatus();
        order.markProcessing();
        if (order.getStatus() != previous) {
            orderRepository.save(order);
            helper.recordStatusHistory(
                    companyId, order.getId(), previous, order.getStatus(),
                    reason != null ? reason : "Order fulfillment started",
                    actorUserId, actorType, now
            );
        }
    }

    @Override
    @Transactional
    public String applyDispatchProgress(
            UUID companyId,
            UUID orderId,
            Map<UUID, BigDecimal> dispatchedByOrderItemId,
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

        for (Map.Entry<UUID, BigDecimal> entry : dispatchedByOrderItemId.entrySet()) {
            SalesOrderItemEntity item = byId.get(entry.getKey());
            if (item == null) {
                throw new BusinessRuleException(
                        "ORDER_ITEM_NOT_FOUND",
                        "Order item " + entry.getKey() + " does not belong to order " + orderId
                );
            }
            item.applyDispatched(entry.getValue());
            itemRepository.save(item);
        }

        boolean allDispatched = items.stream()
                .allMatch(i -> i.remainingDispatchQuantity().compareTo(BigDecimal.ZERO) == 0);
        OrderStatus previous = order.getStatus();
        order.applyDispatchProgress(allDispatched);
        orderRepository.save(order);

        if (order.getStatus() != previous) {
            helper.recordStatusHistory(
                    companyId, order.getId(), previous, order.getStatus(),
                    reason != null ? reason : "Fulfillment dispatched",
                    actorUserId, actorType, now
            );
        }
        return order.getStatus().name();
    }

    private OrderForFulfillmentView toView(SalesOrderEntity order, List<SalesOrderItemEntity> items) {
        return new OrderForFulfillmentView(
                order.getId(),
                order.getCompanyId(),
                order.getOrderNumber(),
                order.getStatus().name(),
                order.getReservationId(),
                order.getCustomerId(),
                order.getCustomerNameSnapshot(),
                order.getDeliveryAddressSnapshot(),
                items.stream().map(i -> new OrderAllocationItemView(
                        i.getId(),
                        i.getProductVariantId(),
                        i.getWarehouseId(),
                        i.getSkuSnapshot(),
                        i.getProductNameSnapshot(),
                        i.getVariantNameSnapshot(),
                        i.getOrderedQuantity(),
                        i.getDispatchedQuantity()
                )).toList()
        );
    }
}

