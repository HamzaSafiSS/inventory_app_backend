package com.company.inventory.inventory.domain;

import com.company.inventory.common.exception.BusinessRuleException;
import com.company.inventory.costing.domain.CostLayerSourceType;
import com.company.inventory.costing.domain.CostLayerStatus;
import com.company.inventory.costing.domain.FifoCostLayerEntity;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class InventoryDomainRulesTest {

    @Test
    void inventoryBalanceCalculatesAvailableAndPreventsOverselling() {
        UUID companyId = UUID.randomUUID();
        UUID warehouseId = UUID.randomUUID();
        UUID variantId = UUID.randomUUID();

        InventoryBalanceEntity balance = new InventoryBalanceEntity(companyId, warehouseId, variantId);
        balance.increaseOnHand(new BigDecimal("15"));
        balance.markDamaged(new BigDecimal("2"), balance.nonDamagedNonQuarantinedOnHand());
        balance.markQuarantined(new BigDecimal("1"), balance.nonDamagedNonQuarantinedOnHand());

        BigDecimal eligible = balance.nonDamagedNonQuarantinedOnHand();
        assertThat(eligible).isEqualByComparingTo("12.0000");
        assertThat(balance.availableFromEligible(eligible)).isEqualByComparingTo("12.0000");

        balance.reserve(new BigDecimal("7"), eligible);
        assertThat(balance.availableFromEligible(eligible)).isEqualByComparingTo("5.0000");

        assertThatThrownBy(() -> balance.reserve(new BigDecimal("6"), eligible))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("Insufficient available stock");

        balance.releaseReservation(new BigDecimal("2"));
        assertThat(balance.availableFromEligible(eligible)).isEqualByComparingTo("7.0000");
    }

    @Test
    void inventoryBatchExcludesExpiredStockFromAvailability() {
        UUID companyId = UUID.randomUUID();
        UUID warehouseId = UUID.randomUUID();
        UUID variantId = UUID.randomUUID();
        LocalDate today = LocalDate.of(2026, 12, 9);

        InventoryBatchEntity expiredBatch = new InventoryBatchEntity(
                companyId, warehouseId, variantId, "LOT-OLD",
                LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 8)
        );
        expiredBatch.increaseOnHand(new BigDecimal("10"), today);
        assertThat(expiredBatch.isExpired(today)).isTrue();
        assertThat(expiredBatch.getStatus()).isEqualTo(BatchStatus.EXPIRED);
        assertThat(expiredBatch.eligibleOnHand(today)).isEqualByComparingTo("0.0000");
        assertThat(expiredBatch.expiredQuantity(today)).isEqualByComparingTo("10.0000");
        assertThat(expiredBatch.availableQuantity(today)).isEqualByComparingTo("0.0000");

        assertThatThrownBy(() -> expiredBatch.reserve(new BigDecimal("1"), today))
                .isInstanceOf(BusinessRuleException.class);
    }

    @Test
    void fifoCostLayerConsumesAndPreservesOriginLineage() {
        UUID companyId = UUID.randomUUID();
        UUID warehouseId = UUID.randomUUID();
        UUID variantId = UUID.randomUUID();
        Instant now = Instant.now();

        FifoCostLayerEntity layer = new FifoCostLayerEntity(
                companyId, warehouseId, variantId, null,
                CostLayerSourceType.STOCK_IN, null, "STK-1",
                null, null, new BigDecimal("125.50"), "ETB",
                new BigDecimal("10"), now, now
        );

        assertThat(layer.consume(new BigDecimal("4"))).isEqualByComparingTo("4.0000");
        assertThat(layer.getRemainingQuantity()).isEqualByComparingTo("6.0000");
        assertThat(layer.getStatus()).isEqualTo(CostLayerStatus.ACTIVE);

        assertThat(layer.consume(new BigDecimal("10"))).isEqualByComparingTo("6.0000");
        assertThat(layer.getRemainingQuantity()).isEqualByComparingTo("0.0000");
        assertThat(layer.getStatus()).isEqualTo(CostLayerStatus.DEPLETED);

        // Historical GOODS_RECEIPT layers remain valid and consumable
        FifoCostLayerEntity legacyLayer = new FifoCostLayerEntity(
                companyId, warehouseId, variantId, null,
                CostLayerSourceType.GOODS_RECEIPT, null, "GRN-1",
                null, null, new BigDecimal("100.00"), "ETB",
                new BigDecimal("5"), now, now
        );
        assertThat(legacyLayer.consume(new BigDecimal("2"))).isEqualByComparingTo("2.0000");
        assertThat(legacyLayer.getRemainingQuantity()).isEqualByComparingTo("3.0000");
    }

    @Test
    void transferRejectsSameWarehouseAndExceedingInTransitOnReceipt() {
        UUID companyId = UUID.randomUUID();
        UUID wh = UUID.randomUUID();
        UUID dst = UUID.randomUUID();

        assertThatThrownBy(() -> new StockTransferEntity(companyId, "TR-1", wh, wh, null, UUID.randomUUID()))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("different");

        StockTransferItemEntity item = new StockTransferItemEntity(
                companyId, UUID.randomUUID(), UUID.randomUUID(), null, null, null, null,
                new BigDecimal("5"), null
        );
        item.markDispatched(null, null, null, null, new BigDecimal("5"), null);
        item.applyReceipt(new BigDecimal("3"), new BigDecimal("1"), BigDecimal.ZERO, "1 damaged");
        assertThat(item.remainingInTransitQuantity()).isEqualByComparingTo("1.0000");
        assertThat(item.hasDiscrepancy()).isTrue();

        assertThatThrownBy(() -> item.applyReceipt(new BigDecimal("2"), BigDecimal.ZERO, BigDecimal.ZERO, null))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("exceeds remaining in-transit");
    }
}

