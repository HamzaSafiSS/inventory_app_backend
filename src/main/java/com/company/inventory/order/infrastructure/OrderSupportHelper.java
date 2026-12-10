package com.company.inventory.order.infrastructure;

import com.company.inventory.common.application.security.AuthenticatedPrincipal;
import com.company.inventory.common.exception.BadRequestException;
import com.company.inventory.common.exception.BusinessRuleException;
import com.company.inventory.common.exception.ForbiddenException;
import com.company.inventory.customer.application.CustomerLookupPort.CustomerAddressSummary;
import com.company.inventory.order.application.OrderTaxPolicyService.OrderTaxPolicyView;
import com.company.inventory.order.application.SalesOrderService.OrderStatusHistoryView;
import com.company.inventory.order.application.SalesOrderService.SalesOrderDetailView;
import com.company.inventory.order.application.SalesOrderService.SalesOrderItemView;
import com.company.inventory.order.application.SalesOrderService.SalesOrderView;
import com.company.inventory.order.domain.CompanyOrderTaxPolicyEntity;
import com.company.inventory.order.domain.DiscountType;
import com.company.inventory.order.domain.OrderSource;
import com.company.inventory.order.domain.OrderStatus;
import com.company.inventory.order.domain.SalesOrderEntity;
import com.company.inventory.order.domain.SalesOrderItemEntity;
import com.company.inventory.order.domain.SalesOrderStatusHistoryEntity;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

@Component
class OrderSupportHelper {

    private final CompanyOrderTaxPolicyRepository taxPolicyRepository;
    private final SalesOrderStatusHistoryRepository historyRepository;

    OrderSupportHelper(
            CompanyOrderTaxPolicyRepository taxPolicyRepository,
            SalesOrderStatusHistoryRepository historyRepository
    ) {
        this.taxPolicyRepository = taxPolicyRepository;
        this.historyRepository = historyRepository;
    }

    UUID requireCompanyId(AuthenticatedPrincipal principal) {
        if (principal == null || principal.activeCompanyId() == null) {
            throw new ForbiddenException("COMPANY_CONTEXT_REQUIRED", "An active company context is required");
        }
        return principal.activeCompanyId();
    }

    void enforceWarehouseAccess(AuthenticatedPrincipal principal, UUID warehouseId) {
        if (warehouseId != null
                && !principal.companyWideLocationAccess()
                && !principal.allowedWarehouseIds().contains(warehouseId)) {
            throw new ForbiddenException("LOCATION_ACCESS_DENIED", "You do not have access to this warehouse");
        }
    }

    CompanyOrderTaxPolicyEntity resolveOrCreateTaxPolicy(UUID companyId) {
        return taxPolicyRepository.findByCompanyId(companyId)
                .orElseGet(() -> taxPolicyRepository.save(new CompanyOrderTaxPolicyEntity(
                        companyId, "VAT", BigDecimal.ZERO, false
                )));
    }

    void recordStatusHistory(
            UUID companyId,
            UUID orderId,
            OrderStatus fromStatus,
            OrderStatus toStatus,
            String reason,
            UUID actorUserId,
            String actorType,
            Instant occurredAt
    ) {
        historyRepository.save(new SalesOrderStatusHistoryEntity(
                companyId,
                orderId,
                fromStatus,
                toStatus,
                trimToNull(reason),
                actorUserId,
                actorType != null ? actorType : "INTERNAL_USER",
                occurredAt
        ));
    }

    String resolveCurrency(String rawCurrency, String companyCurrency) {
        String trimmed = trimToNull(rawCurrency);
        if (trimmed == null) {
            return companyCurrency;
        }
        if (!companyCurrency.equalsIgnoreCase(trimmed)) {
            throw new BusinessRuleException(
                    "UNSUPPORTED_CURRENCY",
                    "Currency must match company default currency: " + companyCurrency
            );
        }
        return companyCurrency;
    }

    OrderSource parseInternalOrderSource(String raw) {
        String trimmed = trimToNull(raw);
        if (trimmed == null) {
            return OrderSource.INTERNAL_STAFF;
        }
        OrderSource parsed;
        try {
            parsed = OrderSource.valueOf(trimmed.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException("INVALID_ORDER_SOURCE", "Invalid orderSource: " + raw);
        }
        if (parsed == OrderSource.CUSTOMER_PORTAL) {
            throw new BadRequestException(
                    "INVALID_ORDER_SOURCE",
                    "Customer portal orders must be placed through the customer portal endpoint"
            );
        }
        return parsed;
    }

    OrderSource parseOrderSourceFilter(String raw) {
        String trimmed = trimToNull(raw);
        if (trimmed == null) {
            return null;
        }
        try {
            return OrderSource.valueOf(trimmed.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException("INVALID_ORDER_SOURCE", "Invalid orderSource: " + raw);
        }
    }

    OrderStatus parseOrderStatus(String raw) {
        String trimmed = trimToNull(raw);
        if (trimmed == null) {
            return null;
        }
        try {
            return OrderStatus.valueOf(trimmed.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException("INVALID_ORDER_STATUS", "Invalid order status: " + raw);
        }
    }

    DiscountType parseDiscountType(String raw) {
        String trimmed = trimToNull(raw);
        if (trimmed == null) {
            return DiscountType.NONE;
        }
        try {
            return DiscountType.valueOf(trimmed.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException("INVALID_DISCOUNT_TYPE", "Invalid discountType: " + raw);
        }
    }

    String formatAddressSnapshot(CustomerAddressSummary address) {
        if (address == null) {
            return null;
        }
        StringBuilder sb = new StringBuilder();
        if (address.country() != null) {
            sb.append(address.country());
        }
        if (address.city() != null) {
            if (!sb.isEmpty()) sb.append(", ");
            sb.append(address.city());
        }
        if (address.subCity() != null) {
            if (!sb.isEmpty()) sb.append(", ");
            sb.append(address.subCity());
        }
        if (address.street() != null) {
            if (!sb.isEmpty()) sb.append(", ");
            sb.append(address.street());
        }
        if (address.addressDescription() != null) {
            if (!sb.isEmpty()) sb.append(" - ");
            sb.append(address.addressDescription());
        }
        return sb.toString();
    }

    String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    OrderTaxPolicyView toTaxPolicyView(CompanyOrderTaxPolicyEntity entity) {
        return new OrderTaxPolicyView(
                entity.getId(),
                entity.getCompanyId(),
                entity.getTaxLabel(),
                entity.getDefaultTaxRatePercent(),
                entity.isShippingTaxable(),
                entity.getUpdatedAt()
        );
    }

    SalesOrderView toOrderView(SalesOrderEntity entity) {
        return new SalesOrderView(
                entity.getId(),
                entity.getCompanyId(),
                entity.getOrderNumber(),
                entity.getOrderSource().name(),
                entity.getCustomerId(),
                entity.getCustomerNameSnapshot(),
                entity.getPrimaryWarehouseId(),
                entity.getCurrency(),
                entity.getTotalPayableAmount(),
                entity.getPaidAmount(),
                entity.getOutstandingBalance(),
                entity.getStatus().name(),
                entity.getReservationExpiresAt(),
                entity.getCreatedAt()
        );
    }

    SalesOrderDetailView toOrderDetailView(
            SalesOrderEntity order,
            List<SalesOrderItemEntity> items,
            List<SalesOrderStatusHistoryEntity> history
    ) {
        return new SalesOrderDetailView(
                order.getId(),
                order.getCompanyId(),
                order.getOrderNumber(),
                order.getOrderSource().name(),
                order.getExternalSourceName(),
                order.getExternalOrderReference(),
                order.getCustomerId(),
                order.getCustomerAccountId(),
                order.getCustomerNameSnapshot(),
                order.getDeliveryAddressId(),
                order.getDeliveryAddressSnapshot(),
                order.getPrimaryWarehouseId(),
                order.getCurrency(),
                order.getSubtotalAmount(),
                order.getItemDiscountTotal(),
                order.getOrderDiscountType().name(),
                order.getOrderDiscountValue(),
                order.getOrderDiscountAmount(),
                order.getShippingCharge(),
                order.isTaxExempt(),
                order.getTaxLabelSnapshot(),
                order.getTaxRatePercentSnapshot(),
                order.getTaxableAmount(),
                order.getTaxAmount(),
                order.getTotalPayableAmount(),
                order.getPaidAmount(),
                order.getOutstandingBalance(),
                order.getStatus().name(),
                order.getReservationId(),
                order.getReservationPolicySnapshot(),
                order.getReservationExpiresAt(),
                order.getCreatedByUserId(),
                order.getSubmittedAt(),
                order.getConfirmedByUserId(),
                order.getConfirmedAt(),
                order.getCancelledByUserId(),
                order.getCancelledAt(),
                order.getCancellationReason(),
                order.getNotes(),
                items.stream().map(this::toOrderItemView).toList(),
                history.stream().map(this::toHistoryView).toList(),
                order.getCreatedAt()
        );
    }

    private SalesOrderItemView toOrderItemView(SalesOrderItemEntity item) {
        return new SalesOrderItemView(
                item.getId(),
                item.getProductVariantId(),
                item.getWarehouseId(),
                item.getSkuSnapshot(),
                item.getProductNameSnapshot(),
                item.getVariantNameSnapshot(),
                item.getOrderedQuantity(),
                item.getDispatchedQuantity(),
                item.getDeliveredQuantity(),
                item.getUnitPrice(),
                item.getDiscountType().name(),
                item.getDiscountValue(),
                item.getDiscountAmount(),
                item.getLineSubtotal(),
                item.getLineNetAmount(),
                item.getNotes()
        );
    }

    private OrderStatusHistoryView toHistoryView(SalesOrderStatusHistoryEntity h) {
        return new OrderStatusHistoryView(
                h.getId(),
                h.getFromStatus() != null ? h.getFromStatus().name() : null,
                h.getToStatus().name(),
                h.getReason(),
                h.getActorUserId(),
                h.getActorType(),
                h.getOccurredAt()
        );
    }
}

