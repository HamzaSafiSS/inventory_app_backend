package com.company.inventory.order.application;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Public application port exposed by {@code order} for the {@code payment} module
 * to validate order ownership, lock orders during allocation, and update paid/outstanding balances
 * without bypassing module boundaries.
 */
public interface OrderPaymentPort {

    OrderPaymentSummary requireOrderForPaymentAllocation(UUID companyId, UUID orderId);

    OrderPaymentSummary applyPaymentAllocation(UUID companyId, UUID orderId, BigDecimal allocatedAmount);

    record OrderPaymentSummary(
            UUID orderId,
            UUID companyId,
            UUID customerId,
            String orderNumber,
            String currency,
            BigDecimal totalPayableAmount,
            BigDecimal paidAmount,
            BigDecimal outstandingBalance,
            String status
    ) {
    }
}

