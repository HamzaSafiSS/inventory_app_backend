package com.company.inventory.returns.infrastructure;

import com.company.inventory.returns.application.ReturnsService.ReturnItemView;
import com.company.inventory.returns.domain.ReturnCondition;
import com.company.inventory.returns.domain.ReturnItemEntity;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class ReturnsCostRedactionTest {

    private final ReturnsSupportHelper returnsHelper = new ReturnsSupportHelper();

    @Test
    void redactsOriginalAcquisitionCostOnReturnItemsWhenCostPermissionMissing() {
        UUID companyId = UUID.randomUUID();
        UUID layerId = UUID.randomUUID();

        ReturnItemEntity item = new ReturnItemEntity(
                companyId,
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                "SKU-01",
                "Laptop",
                "16GB",
                new BigDecimal("2"),
                ReturnCondition.UNOPENED,
                "ETB",
                null
        );
        item.approve();
        item.recordInspection(
                new BigDecimal("2"),
                new BigDecimal("2"),
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                new BigDecimal("4500.00"),
                layerId
        );

        ReturnItemView redacted = returnsHelper.toItemView(item, List.of(), false);
        assertThat(redacted.originalUnitCost()).isNull();
        assertThat(redacted.originalCostLayerId()).isNull();
        assertThat(redacted.restockedQuantity()).isEqualByComparingTo("2.0000");

        ReturnItemView full = returnsHelper.toItemView(item, List.of(), true);
        assertThat(full.originalUnitCost()).isEqualByComparingTo("4500.0000");
        assertThat(full.originalCostLayerId()).isEqualTo(layerId);
    }
}
