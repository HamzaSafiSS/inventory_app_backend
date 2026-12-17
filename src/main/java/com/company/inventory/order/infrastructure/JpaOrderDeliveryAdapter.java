package com.company.inventory.order.infrastructure;

import com.company.inventory.common.exception.BusinessRuleException;
import com.company.inventory.common.exception.ResourceNotFoundException;
import com.company.inventory.customer.application.CustomerLookupPort;
import com.company.inventory.customer.application.CustomerLookupPort.CustomerPortalLinkSummary;
import com.company.inventory.order.application.OrderDeliveryPort;
import com.company.inventory.order.domain.OrderStatus;
import com.company.inventory.order.domain.SalesOrderEntity;
import com.company.inventory.order.domain.SalesOrderItemEntity;
import com.company.inventory.tenant.application.TenantContextPort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
class JpaOrderDeliveryAdapter implements OrderDeliveryPort {

    private final SalesOrderRepository orderRepository;
    private final SalesOrderItemRepository itemRepository;
    private final OrderSupportHelper helper;
    private final CustomerLookupPort customerLookupPort;
    private final TenantContextPort tenantContextPort;

    JpaOrderDeliveryAdapter(
            SalesOrderRepository orderRepository,
            SalesOrderItemRepository itemRepository,
            OrderSupportHelper helper,
            CustomerLookupPort customerLookupPort,
            TenantContextPort tenantContextPort
    ) {
        this.orderRepository = orderRepository;
        this.itemRepository = itemRepository;
        this.helper = helper;
        this.customerLookupPort = customerLookupPort;
        this.tenantContextPort = tenantContextPort;
    }

    @Override
    @Transactional(readOnly = true)
    public OrderForDeliveryView requireOrderForDelivery(UUID companyId, UUID orderId) {
        tenantContextPort.applyTransactionTenantContext(companyId);
        SalesOrderEntity order = orderRepository.findByIdAndCompanyId(orderId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("SalesOrder", orderId));
        List<SalesOrderItemEntity> items = itemRepository
                .findAllByCompanyIdAndSalesOrderIdOrderByCreatedAtAsc(companyId, orderId);
        return toView(order, items);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<OrderForDeliveryView> findOrderForPortalTracking(
            UUID customerAccountId,
            List<UUID> linkedCustomerIds,
            UUID orderId
    ) {
        if (linkedCustomerIds == null || linkedCustomerIds.isEmpty()) {
            return Optional.empty();
        }
        Set<UUID> allowedCustomerIds = new HashSet<>(linkedCustomerIds);
        List<CustomerPortalLinkSummary> activeLinks = customerLookupPort.findActivePortalLinks(customerAccountId);
        for (CustomerPortalLinkSummary link : activeLinks) {
            if (!allowedCustomerIds.contains(link.customerId())) {
                continue;
            }
            tenantContextPort.applyTransactionTenantContext(link.companyId());
            Optional<SalesOrderEntity> found = orderRepository.findByIdAndCompanyId(orderId, link.companyId())
                    .filter(o -> o.getCustomerId().equals(link.customerId()));
            if (found.isPresent()) {
                SalesOrderEntity o = found.get();
                return Optional.of(toView(
                        o,
                        itemRepository.findAllByCompanyIdAndSalesOrderIdOrderByCreatedAtAsc(o.getCompanyId(), o.getId())
                ));
            }
        }
        return Optional.empty();
    }

    @Override
    @Transactional
    public String applyDeliveryProgress(
            UUID companyId,
            UUID orderId,
            Map<UUID, BigDecimal> deliveredByOrderItemId,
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

        for (Map.Entry<UUID, BigDecimal> entry : deliveredByOrderItemId.entrySet()) {
            SalesOrderItemEntity item = byId.get(entry.getKey());
            if (item == null) {
                throw new BusinessRuleException(
                        "ORDER_ITEM_NOT_FOUND",
                        "Order item " + entry.getKey() + " does not belong to order " + orderId
                );
            }
            item.applyDelivered(entry.getValue());
            itemRepository.save(item);
        }

        boolean allDelivered = items.stream()
                .allMatch(i -> i.getDeliveredQuantity().compareTo(i.getOrderedQuantity()) == 0);
        OrderStatus previous = order.getStatus();
        order.applyDeliveryProgress(allDelivered);
        orderRepository.save(order);

        if (order.getStatus() != previous) {
            helper.recordStatusHistory(
                    companyId, order.getId(), previous, order.getStatus(),
                    reason != null ? reason : "Order delivery completed",
                    actorUserId, actorType, now
            );
        }
        return order.getStatus().name();
    }

    private OrderForDeliveryView toView(SalesOrderEntity order, List<SalesOrderItemEntity> items) {
        return new OrderForDeliveryView(
                order.getId(),
                order.getCompanyId(),
                order.getOrderNumber(),
                order.getStatus().name(),
                order.getCustomerId(),
                order.getCustomerAccountId(),
                order.getCustomerNameSnapshot(),
                order.getDeliveryAddressId(),
                order.getDeliveryAddressSnapshot(),
                order.getCreatedAt(),
                order.getConfirmedAt(),
                items.stream().map(i -> new OrderDeliveryItemView(
                        i.getId(),
                        i.getProductVariantId(),
                        i.getWarehouseId(),
                        i.getSkuSnapshot(),
                        i.getProductNameSnapshot(),
                        i.getVariantNameSnapshot(),
                        i.getOrderedQuantity(),
                        i.getDispatchedQuantity(),
                        i.getDeliveredQuantity()
                )).toList()
        );
    }
}

