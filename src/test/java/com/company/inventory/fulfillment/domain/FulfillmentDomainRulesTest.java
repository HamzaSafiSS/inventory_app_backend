package com.company.inventory.fulfillment.domain;

import com.company.inventory.common.exception.BusinessRuleException;
import com.company.inventory.common.exception.ConflictException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FulfillmentDomainRulesTest {

    @Test
    void fulfillmentLifecycle_transitionsThroughPickPackReadyDispatch() {
        UUID companyId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        UUID warehouseId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        Instant now = Instant.now();

        FulfillmentEntity fulfillment = new FulfillmentEntity(
                companyId, "FUL-001", orderId, warehouseId, UUID.randomUUID(), userId, userId, null
        );
        assertThat(fulfillment.getStatus()).isEqualTo(FulfillmentStatus.PENDING);

        fulfillment.startPicking(userId);
        assertThat(fulfillment.getStatus()).isEqualTo(FulfillmentStatus.PICKING);

        fulfillment.completePicking(true, null, now);
        assertThat(fulfillment.getStatus()).isEqualTo(FulfillmentStatus.PICKED);

        fulfillment.recordPacking(false, "Box 1 packed partially");
        assertThat(fulfillment.getStatus()).isEqualTo(FulfillmentStatus.PACKING);

        fulfillment.recordPacking(true, null);
        assertThat(fulfillment.getStatus()).isEqualTo(FulfillmentStatus.PACKED);

        fulfillment.markReadyForDispatch(userId, now);
        assertThat(fulfillment.getStatus()).isEqualTo(FulfillmentStatus.READY_FOR_DISPATCH);

        fulfillment.dispatch(now);
        assertThat(fulfillment.getStatus()).isEqualTo(FulfillmentStatus.DISPATCHED);
        assertThat(fulfillment.getDispatchedAt()).isEqualTo(now);
        assertThat(fulfillment.getCompletedAt()).isEqualTo(now);
    }

    @Test
    void dispatch_whenAlreadyDispatched_throwsConflictException() {
        Instant now = Instant.now();
        FulfillmentEntity fulfillment = new FulfillmentEntity(
                UUID.randomUUID(), "FUL-002", UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), null
        );
        fulfillment.startPicking(null);
        fulfillment.completePicking(true, null, now);
        fulfillment.recordPacking(true, null);
        fulfillment.dispatch(now);

        assertThatThrownBy(() -> fulfillment.dispatch(now))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("already been dispatched");
    }

    @Test
    void dispatch_beforePackingComplete_throwsBusinessRuleException() {
        Instant now = Instant.now();
        FulfillmentEntity fulfillment = new FulfillmentEntity(
                UUID.randomUUID(), "FUL-003", UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), null
        );
        fulfillment.startPicking(null);
        fulfillment.completePicking(true, null, now);

        assertThatThrownBy(() -> fulfillment.dispatch(now))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("PACKED or READY_FOR_DISPATCH");
    }

    @Test
    void pickingItem_enforcesQuantityBoundsAcrossPickPackAndDispatch() {
        PickingTaskItemEntity item = new PickingTaskItemEntity(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                "SKU-100",
                "A-01-01",
                new BigDecimal("10.0000")
        );

        assertThatThrownBy(() -> item.recordPick(
                new BigDecimal("11.0000"), BigDecimal.ZERO, null, null, null, null, null
        ))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("cannot exceed allocated/requested quantity");

        assertThatThrownBy(() -> item.recordPick(
                new BigDecimal("8.0000"), new BigDecimal("2.0000"), null, null, null, null, null
        ))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("Discrepancy reason is required");

        item.recordPick(
                new BigDecimal("8.0000"),
                new BigDecimal("2.0000"),
                null,
                null,
                null,
                "2 damaged in bin",
                "A-01-01"
        );
        assertThat(item.getPickingStatus()).isEqualTo(PickingItemStatus.SHORTAGE);

        assertThatThrownBy(() -> item.recordPack(new BigDecimal("9.0000")))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("cannot exceed picked quantity");

        item.recordPack(new BigDecimal("8.0000"));
        assertThat(item.getPackedQuantity()).isEqualByComparingTo("8.0000");

        assertThatThrownBy(() -> item.recordDispatched(new BigDecimal("9.0000"), UUID.randomUUID()))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("cannot exceed packed quantity");

        UUID movementId = UUID.randomUUID();
        item.recordDispatched(new BigDecimal("8.0000"), movementId);
        assertThat(item.getDispatchedQuantity()).isEqualByComparingTo("8.0000");
        assertThat(item.getInventoryMovementId()).isEqualTo(movementId);
    }

    @Test
    void failOrCancel_whenAlreadyDispatched_isRejected() {
        Instant now = Instant.now();
        FulfillmentEntity fulfillment = new FulfillmentEntity(
                UUID.randomUUID(), "FUL-004", UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), null
        );
        fulfillment.startPicking(null);
        fulfillment.completePicking(true, null, now);
        fulfillment.recordPacking(true, null);
        fulfillment.dispatch(now);

        assertThatThrownBy(() -> fulfillment.cancel("Customer changed mind", now))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("already dispatched");
        assertThatThrownBy(() -> fulfillment.fail("Carrier issue", now))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("already dispatched");
    }
}

