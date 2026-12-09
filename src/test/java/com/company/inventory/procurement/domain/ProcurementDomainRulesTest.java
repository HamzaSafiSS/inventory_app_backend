package com.company.inventory.procurement.domain;

import com.company.inventory.common.exception.BusinessRuleException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ProcurementDomainRulesTest {

    @Test
    void procurementPolicyThresholdAndSegregationRulesWorkAsExpected() {
        UUID companyId = UUID.randomUUID();
        CompanyProcurementPolicyEntity policy = new CompanyProcurementPolicyEntity(
                companyId, true, new BigDecimal("500.00"), false
        );

        assertThat(policy.requiresApprovalForAmount(new BigDecimal("499.99"))).isFalse();
        assertThat(policy.requiresApprovalForAmount(new BigDecimal("500.00"))).isTrue();
        assertThat(policy.requiresApprovalForAmount(new BigDecimal("1200.00"))).isTrue();

        policy.updatePolicy(false, null, true);
        assertThat(policy.requiresApprovalForAmount(new BigDecimal("100000.00"))).isFalse();

        assertThatThrownBy(() -> policy.updatePolicy(true, new BigDecimal("-1.00"), false))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("zero or greater");
    }

    @Test
    void purchaseOrderApprovalSegregationRejectionCancellationAndOverReceiptInvariants() {
        UUID companyId = UUID.randomUUID();
        UUID creatorId = UUID.randomUUID();
        UUID approverId = UUID.randomUUID();
        Instant now = Instant.now();

        PurchaseOrderEntity po = new PurchaseOrderEntity(
                companyId,
                "PO-001",
                UUID.randomUUID(),
                UUID.randomUUID(),
                null,
                "SUP-1",
                "Addis Supplier",
                "ETB",
                new BigDecimal("1000.00"),
                null,
                creatorId,
                null
        );

        po.submit(true, now);
        assertThat(po.getStatus()).isEqualTo(PurchaseOrderStatus.PENDING_APPROVAL);

        assertThatThrownBy(() -> po.approve(creatorId, false, now))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("creator cannot approve");

        po.approve(approverId, false, now);
        assertThat(po.getStatus()).isEqualTo(PurchaseOrderStatus.APPROVED);

        PurchaseOrderItemEntity item = new PurchaseOrderItemEntity(
                companyId,
                UUID.randomUUID(),
                null,
                UUID.randomUUID(),
                "SKU-1",
                "SUP-SKU-1",
                "Coffee",
                "1kg Pack",
                new BigDecimal("10"),
                new BigDecimal("100.00"),
                null
        );

        // 4 accepted + 1 damaged + 1 quarantined = 6 entered stock, 1 rejected, 1 short = 8 accounted (<= 10)
        item.applyReceiptInspection(new BigDecimal("6"), new BigDecimal("1"), new BigDecimal("1"));
        assertThat(item.getReceivedQuantity()).isEqualByComparingTo("6");
        assertThat(item.remainingOpenQuantity()).isEqualByComparingTo("4");

        // Attempting 5 more when only 4 remain open fails with over-receipt error
        assertThatThrownBy(() -> item.applyReceiptInspection(new BigDecimal("5"), BigDecimal.ZERO, BigDecimal.ZERO))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("exceeds remaining open quantity");

        // Attempting 3 accepted + 2 rejected = 5 physical (> 4 open) also fails
        assertThatThrownBy(() -> item.applyReceiptInspection(new BigDecimal("3"), new BigDecimal("2"), BigDecimal.ZERO))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("exceeds remaining open quantity");

        // Cancellation fails once any quantity has been received
        assertThatThrownBy(() -> po.cancel(approverId, "Late cancel", item.getReceivedQuantity(), now))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("cannot be cancelled after goods have been received");
    }

    @Test
    void purchaseRequestConversionBoundsAndGoodsReceiptInspectionOutcomeClassification() {
        UUID companyId = UUID.randomUUID();
        UUID requesterId = UUID.randomUUID();
        UUID approverId = UUID.randomUUID();
        Instant now = Instant.now();

        PurchaseRequestEntity pr = new PurchaseRequestEntity(
                companyId, "PR-100", UUID.randomUUID(), "Restock W1", null, null, requesterId
        );
        PurchaseRequestItemEntity prItem = new PurchaseRequestItemEntity(
                companyId, UUID.randomUUID(), UUID.randomUUID(), null,
                "SKU-2", "Tea", "Box", new BigDecimal("12"), new BigDecimal("50.00"), "ETB", null
        );

        pr.submit(now);
        assertThat(pr.getStatus()).isEqualTo(PurchaseRequestStatus.PENDING_APPROVAL);

        assertThatThrownBy(() -> pr.approve(requesterId, false, now))
                .isInstanceOf(BusinessRuleException.class);

        pr.approve(approverId, false, now);
        assertThat(pr.getStatus()).isEqualTo(PurchaseRequestStatus.APPROVED);

        prItem.recordConverted(new BigDecimal("5"));
        pr.applyConversionProgress(false);
        assertThat(pr.getStatus()).isEqualTo(PurchaseRequestStatus.PARTIALLY_CONVERTED);
        assertThat(prItem.remainingConvertibleQuantity()).isEqualByComparingTo("7");

        assertThatThrownBy(() -> prItem.recordConverted(new BigDecimal("8")))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("remaining on purchase request item");

        prItem.recordConverted(new BigDecimal("7"));
        pr.applyConversionProgress(true);
        assertThat(pr.getStatus()).isEqualTo(PurchaseRequestStatus.CONVERTED);

        GoodsReceiptItemEntity mixed = new GoodsReceiptItemEntity(
                companyId, UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                new BigDecimal("3"), new BigDecimal("1"), BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                new BigDecimal("50.00"), "ETB", null, null, null, null, null, null, "1 box crushed", null
        );
        assertThat(mixed.getInspectionOutcome()).isEqualTo(InspectionOutcome.MIXED);
        assertThat(mixed.stockEnteringQuantity()).isEqualByComparingTo("4");

        GoodsReceiptItemEntity clean = new GoodsReceiptItemEntity(
                companyId, UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                new BigDecimal("5"), BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                new BigDecimal("50.00"), "ETB", null, null, null, null, null, null, null, null
        );
        assertThat(clean.getInspectionOutcome()).isEqualTo(InspectionOutcome.ACCEPTED);
        assertThat(clean.stockEnteringQuantity()).isEqualByComparingTo("5");
    }
}
