package com.company.inventory.payment.application;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Public application port exposed by {@code payment} for the {@code returns} module to read the
 * amount actually paid against an order. Refund records themselves are owned by {@code returns};
 * this port only supplies the eligible paid baseline and never executes money transfers.
 */
public interface PaymentRefundPort {

    OrderPaidAmountView getOrderPaidAmount(UUID companyId, UUID salesOrderId);

    record OrderPaidAmountView(
            UUID salesOrderId,
            String currency,
            BigDecimal totalPaidAmount
    ) {
    }
}
