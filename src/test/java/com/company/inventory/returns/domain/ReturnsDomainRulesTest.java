package com.company.inventory.returns.domain;

import com.company.inventory.common.exception.BusinessRuleException;
import com.company.inventory.common.exception.ConflictException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ReturnsDomainRulesTest {

    @Test
    void returnRequest_lifecycleIsSequentialAndRejectsInvalidTransitions() {
        UUID companyId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        Instant now = Instant.now();

        ReturnRequestEntity request = new ReturnRequestEntity(
                companyId,
                UUID.randomUUID(),
                UUID.randomUUID(),
                "RET-001",
                "SO-001",
                "Selamawit Bekele",
                "Item arrived damaged",
                "ETB",
                userId,
                null
        );
        assertThat(request.getReturnStatus()).isEqualTo(ReturnStatus.REQUESTED);

        // Cannot receive or inspect before approval
        assertThatThrownBy(request::markReceived)
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("APPROVED");
        assertThatThrownBy(request::markInspected)
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("RECEIVED");

        request.approve(userId, now);
        assertThat(request.getReturnStatus()).isEqualTo(ReturnStatus.APPROVED);
        assertThat(request.getApprovedByUserId()).isEqualTo(userId);

        // Cannot approve twice
        assertThatThrownBy(() -> request.approve(userId, now))
                .isInstanceOf(BusinessRuleException.class);

        request.markReceived();
        assertThat(request.getReturnStatus()).isEqualTo(ReturnStatus.RECEIVED);
        request.markInspected();
        assertThat(request.getReturnStatus()).isEqualTo(ReturnStatus.INSPECTED);
        request.complete(now);
        assertThat(request.getReturnStatus()).isEqualTo(ReturnStatus.COMPLETED);
        assertThat(request.getCompletedAt()).isEqualTo(now);
    }

    @Test
    void returnRequest_rejectionRequiresReasonAndBlocksAfterReceipt() {
        UUID companyId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();

        ReturnRequestEntity request = new ReturnRequestEntity(
                companyId, UUID.randomUUID(), UUID.randomUUID(), "RET-002", "SO-002",
                "Customer", "Changed mind", "ETB", userId, null
        );
        assertThatThrownBy(() -> request.reject(userId, " ", Instant.now()))
                .isInstanceOf(IllegalArgumentException.class);
        request.reject(userId, "Outside return window", Instant.now());
        assertThat(request.getReturnStatus()).isEqualTo(ReturnStatus.REJECTED);
        assertThatThrownBy(() -> request.reject(userId, "Again", Instant.now()))
                .isInstanceOf(ConflictException.class);
    }

    @Test
    void returnItem_inspectionRequiresDispositionQuantitiesToMatchReceipt() {
        UUID companyId = UUID.randomUUID();
        ReturnItemEntity item = new ReturnItemEntity(
                companyId, UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                "SKU-1", "Product", "Variant", new BigDecimal("5.0000"),
                ReturnCondition.UNOPENED, "ETB", null
        );
        item.approve();
        assertThat(item.getApprovedQuantity()).isEqualByComparingTo("5");

        // Disposition quantities must equal received
        assertThatThrownBy(() -> item.recordInspection(
                new BigDecimal("3"), new BigDecimal("2"), BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                new BigDecimal("10.00"), null))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("equal the received quantity");

        // Restocking requires the original consumed cost
        assertThatThrownBy(() -> item.recordInspection(
                new BigDecimal("2"), new BigDecimal("2"), BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                null, null))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("original consumed unit cost");

        item.recordInspection(
                new BigDecimal("2"), new BigDecimal("1"), new BigDecimal("1"), BigDecimal.ZERO, BigDecimal.ZERO,
                new BigDecimal("10.00"), null);
        assertThat(item.getReceivedQuantity()).isEqualByComparingTo("2");
        assertThat(item.getRestockedQuantity()).isEqualByComparingTo("1");
        assertThat(item.getDamagedQuantity()).isEqualByComparingTo("1");
        assertThat(item.isInspected()).isTrue();

        // Cannot receive more than the approved quantity
        assertThatThrownBy(() -> item.recordInspection(
                new BigDecimal("6"), new BigDecimal("6"), BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                new BigDecimal("10.00"), null))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("exceeds approved");
    }

    @Test
    void refundAmount_composesProductAdjustmentsAndRejectsNegativeResult() {
        assertThat(RefundItemEntity.computeRefundAmount(
                new BigDecimal("100.00"), new BigDecimal("10.00"), new BigDecimal("15.00"), new BigDecimal("5.00")))
                .isEqualByComparingTo("110.00");

        assertThatThrownBy(() -> RefundItemEntity.computeRefundAmount(
                new BigDecimal("10.00"), new BigDecimal("20.00"), BigDecimal.ZERO, BigDecimal.ZERO))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("cannot be negative");
    }

    @Test
    void refund_canOnlyBeRecordedOnceFromPending() {
        UUID companyId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        Instant now = Instant.now();

        RefundEntity refund = new RefundEntity(
                companyId, UUID.randomUUID(), UUID.randomUUID(), "RFD-001", "ETB",
                new BigDecimal("50.00"), "PAY-REF", null
        );
        assertThat(refund.getRefundStatus()).isEqualTo(RefundStatus.PENDING);

        refund.record(userId, now, "BANK-TX-9", "Settled externally");
        assertThat(refund.getRefundStatus()).isEqualTo(RefundStatus.RECORDED);
        assertThat(refund.getPaymentReference()).isEqualTo("BANK-TX-9");
        assertThat(refund.getSettledAt()).isEqualTo(now);

        assertThatThrownBy(() -> refund.record(userId, now, null, null))
                .isInstanceOf(ConflictException.class);
    }
}
