package com.company.inventory.inventory.domain;

import com.company.inventory.common.domain.MoneyConstants;
import com.company.inventory.common.domain.TenantScopedEntity;
import com.company.inventory.common.exception.BusinessRuleException;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "stock_transfer_cost_slices")
public class StockTransferCostSliceEntity extends TenantScopedEntity {

    @Column(name = "transfer_item_id", nullable = false)
    private UUID transferItemId;

    @Column(name = "source_cost_layer_id", nullable = false)
    private UUID sourceCostLayerId;

    @Column(name = "origin_cost_layer_id", nullable = false)
    private UUID originCostLayerId;

    @Column(
            name = "unit_cost",
            nullable = false,
            precision = MoneyConstants.DATABASE_PRECISION,
            scale = MoneyConstants.DATABASE_SCALE
    )
    private BigDecimal unitCost;

    @Column(name = "currency", nullable = false, length = 3)
    private String currency;

    @Column(
            name = "dispatched_quantity",
            nullable = false,
            precision = MoneyConstants.DATABASE_PRECISION,
            scale = MoneyConstants.DATABASE_SCALE
    )
    private BigDecimal dispatchedQuantity;

    @Column(
            name = "remaining_in_transit_quantity",
            nullable = false,
            precision = MoneyConstants.DATABASE_PRECISION,
            scale = MoneyConstants.DATABASE_SCALE
    )
    private BigDecimal remainingInTransitQuantity;

    @Column(name = "acquired_at", nullable = false)
    private Instant acquiredAt;

    @Column(name = "sequence_order", nullable = false)
    private int sequenceOrder;

    protected StockTransferCostSliceEntity() {
    }

    public StockTransferCostSliceEntity(
            UUID companyId,
            UUID transferItemId,
            UUID sourceCostLayerId,
            UUID originCostLayerId,
            BigDecimal unitCost,
            String currency,
            BigDecimal dispatchedQuantity,
            Instant acquiredAt,
            int sequenceOrder
    ) {
        assignCompanyId(companyId);
        this.transferItemId = Objects.requireNonNull(transferItemId, "transferItemId is required");
        this.sourceCostLayerId = Objects.requireNonNull(sourceCostLayerId, "sourceCostLayerId is required");
        this.originCostLayerId = Objects.requireNonNull(originCostLayerId, "originCostLayerId is required");
        this.unitCost = MoneyConstants.normalizeStorageAmount(unitCost);
        this.currency = currency != null && !currency.isBlank() ? currency : MoneyConstants.DEFAULT_CURRENCY_CODE;
        this.dispatchedQuantity = MoneyConstants.normalizeStorageAmount(dispatchedQuantity);
        this.remainingInTransitQuantity = this.dispatchedQuantity;
        this.acquiredAt = Objects.requireNonNull(acquiredAt, "acquiredAt is required");
        this.sequenceOrder = sequenceOrder;
    }

    public BigDecimal consumeForReceipt(BigDecimal requested) {
        BigDecimal req = MoneyConstants.normalizeStorageAmount(requested);
        if (req.compareTo(BigDecimal.ZERO) <= 0 || this.remainingInTransitQuantity.compareTo(BigDecimal.ZERO) <= 0) {
            return BigDecimal.ZERO;
        }
        BigDecimal taken = this.remainingInTransitQuantity.min(req);
        this.remainingInTransitQuantity = MoneyConstants.normalizeStorageAmount(
                this.remainingInTransitQuantity.subtract(taken));
        if (this.remainingInTransitQuantity.compareTo(BigDecimal.ZERO) < 0) {
            throw new BusinessRuleException("INVALID_SLICE_CONSUMPTION", "Slice quantity underflow");
        }
        return taken;
    }

    public UUID getTransferItemId() {
        return transferItemId;
    }

    public UUID getSourceCostLayerId() {
        return sourceCostLayerId;
    }

    public UUID getOriginCostLayerId() {
        return originCostLayerId;
    }

    public BigDecimal getUnitCost() {
        return unitCost;
    }

    public String getCurrency() {
        return currency;
    }

    public BigDecimal getDispatchedQuantity() {
        return dispatchedQuantity;
    }

    public BigDecimal getRemainingInTransitQuantity() {
        return remainingInTransitQuantity;
    }

    public Instant getAcquiredAt() {
        return acquiredAt;
    }

    public int getSequenceOrder() {
        return sequenceOrder;
    }
}

