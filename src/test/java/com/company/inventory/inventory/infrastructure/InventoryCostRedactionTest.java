package com.company.inventory.inventory.infrastructure;

import com.company.inventory.inventory.application.InventoryOperationsPort.MovementView;
import com.company.inventory.inventory.application.InventoryService.StockAdjustmentView;
import com.company.inventory.inventory.domain.AdjustmentType;
import com.company.inventory.inventory.domain.InventoryMovementEntity;
import com.company.inventory.inventory.domain.MovementType;
import com.company.inventory.inventory.domain.StockAdjustmentEntity;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class InventoryCostRedactionTest {

    private final InventorySupportHelper inventoryHelper =
            new InventorySupportHelper(null, null, null, new ObjectMapper());

    @Test
    void redactsUnitCostAndTotalCostOnMovementsAndAdjustmentsWhenCostPermissionMissing() {
        UUID companyId = UUID.randomUUID();
        UUID warehouseId = UUID.randomUUID();
        UUID variantId = UUID.randomUUID();

        InventoryMovementEntity movement = new InventoryMovementEntity(
                companyId,
                warehouseId,
                variantId,
                MovementType.DISPATCH,
                new BigDecimal("2"),
                new BigDecimal("10"),
                new BigDecimal("8"),
                new BigDecimal("2"),
                BigDecimal.ZERO,
                new BigDecimal("125.50"),
                new BigDecimal("251.00"),
                "ETB",
                null,
                null,
                null,
                "[]",
                "FULFILLMENT",
                UUID.randomUUID(),
                "FUL-100",
                "Order dispatch",
                UUID.randomUUID(),
                "INTERNAL_USER",
                Instant.now()
        );

        MovementView redactedMovement = inventoryHelper.toMovementView(movement, false);
        assertThat(redactedMovement.unitCost()).isNull();
        assertThat(redactedMovement.totalCost()).isNull();
        assertThat(redactedMovement.quantity()).isEqualByComparingTo("2.0000");

        MovementView fullMovement = inventoryHelper.toMovementView(movement, true);
        assertThat(fullMovement.unitCost()).isEqualByComparingTo("125.5000");
        assertThat(fullMovement.totalCost()).isEqualByComparingTo("251.0000");

        StockAdjustmentEntity adjustment = new StockAdjustmentEntity(
                companyId,
                warehouseId,
                variantId,
                null,
                AdjustmentType.INCREASE,
                new BigDecimal("3"),
                new BigDecimal("90.00"),
                new BigDecimal("270.00"),
                "ETB",
                "COUNT_GAIN",
                "Cycle count",
                "CNT-1",
                UUID.randomUUID(),
                UUID.randomUUID(),
                Instant.now()
        );

        StockAdjustmentView redactedAdjustment = inventoryHelper.toAdjustmentView(adjustment, false);
        assertThat(redactedAdjustment.unitCost()).isNull();
        assertThat(redactedAdjustment.totalCost()).isNull();

        StockAdjustmentView fullAdjustment = inventoryHelper.toAdjustmentView(adjustment, true);
        assertThat(fullAdjustment.unitCost()).isEqualByComparingTo("90.0000");
        assertThat(fullAdjustment.totalCost()).isEqualByComparingTo("270.0000");
    }
}
