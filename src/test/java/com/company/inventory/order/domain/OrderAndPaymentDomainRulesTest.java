package com.company.inventory.order.domain;

import com.company.inventory.common.exception.BusinessRuleException;
import com.company.inventory.common.exception.ConflictException;
import com.company.inventory.payment.domain.PaymentEntity;
import com.company.inventory.payment.domain.PaymentMethod;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OrderAndPaymentDomainRulesTest {

    @Test
    void calculationSequenceDiscountsShippingAndTaxWorkDeterministically() {
        UUID companyId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();

        // Line 1: 2 * 500 = 1000, 10% item discount -> 100 discount, net = 900
        SalesOrderItemEntity item1 = new SalesOrderItemEntity(
                companyId, orderId, UUID.randomUUID(), UUID.randomUUID(),
                "SKU-1", "Laptop", "16GB",
                new BigDecimal("2"), new BigDecimal("500.00"),
                DiscountType.PERCENTAGE, new BigDecimal("10"), null
        );
        assertThat(item1.getLineSubtotal()).isEqualByComparingTo("1000.0000");
        assertThat(item1.getDiscountAmount()).isEqualByComparingTo("100.0000");
        assertThat(item1.getLineNetAmount()).isEqualByComparingTo("900.0000");

        // Order: order fixed discount = 100 -> net after discounts = 800, shipping = 50, VAT = 15%
        SalesOrderEntity order = new SalesOrderEntity(
                companyId, "SO-001", OrderSource.INTERNAL_STAFF, null, null,
                UUID.randomUUID(), null, "Customer A", null, null, null, "ETB",
                DiscountType.FIXED, new BigDecimal("100.00"), new BigDecimal("50.00"),
                false, "VAT", new BigDecimal("15.00"), UUID.randomUUID(), null
        );

        // shippingTaxable = false -> taxable = 800, tax = 120, total = 800 + 50 + 120 = 970
        order.recalculateTotals(item1.getLineSubtotal(), item1.getDiscountAmount(), false);
        assertThat(order.getTaxableAmount()).isEqualByComparingTo("800.0000");
        assertThat(order.getTaxAmount()).isEqualByComparingTo("120.0000");
        assertThat(order.getTotalPayableAmount()).isEqualByComparingTo("970.0000");
        assertThat(order.getOutstandingBalance()).isEqualByComparingTo("970.0000");

        // shippingTaxable = true -> taxable = 850, tax = 127.50, total = 800 + 50 + 127.50 = 977.50
        order.recalculateTotals(item1.getLineSubtotal(), item1.getDiscountAmount(), true);
        assertThat(order.getTaxableAmount()).isEqualByComparingTo("850.0000");
        assertThat(order.getTaxAmount()).isEqualByComparingTo("127.5000");
        assertThat(order.getTotalPayableAmount()).isEqualByComparingTo("977.5000");

        // taxExempt = true -> tax = 0
        SalesOrderEntity exemptOrder = new SalesOrderEntity(
                companyId, "SO-002", OrderSource.CASHIER, null, null,
                UUID.randomUUID(), null, "Exempt NGO", null, null, null, "ETB",
                DiscountType.NONE, BigDecimal.ZERO, new BigDecimal("50.00"),
                true, "VAT", new BigDecimal("15.00"), UUID.randomUUID(), null
        );
        exemptOrder.recalculateTotals(new BigDecimal("1000"), BigDecimal.ZERO, true);
        assertThat(exemptOrder.getTaxAmount()).isEqualByComparingTo("0.0000");
        assertThat(exemptOrder.getTotalPayableAmount()).isEqualByComparingTo("1050.0000");
    }

    @Test
    void orderConfirmationCancellationDispatchGuardAndPaymentAllocationBounds() {
        UUID companyId = UUID.randomUUID();
        UUID actorId = UUID.randomUUID();
        Instant now = Instant.now();

        SalesOrderEntity order = new SalesOrderEntity(
                companyId, "SO-100", OrderSource.INTERNAL_STAFF, null, null,
                UUID.randomUUID(), null, "Customer B", null, null, null, "ETB",
                DiscountType.NONE, BigDecimal.ZERO, BigDecimal.ZERO,
                false, "VAT", BigDecimal.ZERO, actorId, null
        );
        order.recalculateTotals(new BigDecimal("500.00"), BigDecimal.ZERO, false);

        order.submit(now);
        assertThat(order.getStatus()).isEqualTo(OrderStatus.PENDING_CONFIRMATION);

        UUID resId = UUID.randomUUID();
        order.confirm(resId, "STAFF_NO_AUTO_EXPIRY", null, actorId, now);
        assertThat(order.getStatus()).isEqualTo(OrderStatus.CONFIRMED);

        // Duplicate confirmation rejected with ConflictException
        assertThatThrownBy(() -> order.confirm(resId, "STAFF_NO_AUTO_EXPIRY", null, actorId, now))
                .isInstanceOf(ConflictException.class);

        // Payment allocation updates paidAmount & outstandingBalance
        PaymentEntity payment = new PaymentEntity(
                companyId, "PAY-1", order.getCustomerId(), PaymentMethod.MOBILE_MONEY,
                "TELEBIRR-123", "ETB", new BigDecimal("400.00"), now, actorId, null
        );
        payment.allocate(new BigDecimal("300.00"));
        order.applyPaymentAllocation(new BigDecimal("300.00"));
        assertThat(payment.getUnallocatedAmount()).isEqualByComparingTo("100.0000");
        assertThat(order.getPaidAmount()).isEqualByComparingTo("300.0000");
        assertThat(order.getOutstandingBalance()).isEqualByComparingTo("200.0000");

        // Over-allocation against payment fails
        assertThatThrownBy(() -> payment.allocate(new BigDecimal("150.00")))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("unallocated payment balance");

        // Over-allocation against order outstanding fails
        assertThatThrownBy(() -> order.applyPaymentAllocation(new BigDecimal("250.00")))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("outstanding balance");

        // Dispatched order cannot be cancelled
        order.markDispatched();
        assertThatThrownBy(() -> order.cancel(actorId, "Too late", now))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("Dispatched orders cannot be cancelled");
    }
}

