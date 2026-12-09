package com.company.inventory.inventory.domain;

import com.company.inventory.common.domain.MoneyConstants;
import com.company.inventory.common.domain.TenantScopedEntity;
import com.company.inventory.common.exception.BusinessRuleException;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "stock_count_items")
public class StockCountItemEntity extends TenantScopedEntity {

    @Column(name = "stock_count_id", nullable = false)
    private UUID stockCountId;

    @Column(name = "product_variant_id", nullable = false)
    private UUID productVariantId;

    @Column(name = "batch_id")
    private UUID batchId;

    @Column(
            name = "expected_quantity",
            nullable = false,
            precision = MoneyConstants.DATABASE_PRECISION,
            scale = MoneyConstants.DATABASE_SCALE
    )
    private BigDecimal expectedQuantity;

    @Column(
            name = "counted_quantity",
            precision = MoneyConstants.DATABASE_PRECISION,
            scale = MoneyConstants.DATABASE_SCALE
    )
    private BigDecimal countedQuantity;

    @Column(
            name = "discrepancy_quantity",
            precision = MoneyConstants.DATABASE_PRECISION,
            scale = MoneyConstants.DATABASE_SCALE
    )
    private BigDecimal discrepancyQuantity;

    @Column(name = "variance_reason", columnDefinition = "TEXT")
    private String varianceReason;

    @Column(name = "adjustment_applied", nullable = false)
    private boolean adjustmentApplied;

    @Column(name = "movement_id")
    private UUID movementId;

    protected StockCountItemEntity() {
    }

    public StockCountItemEntity(
            UUID companyId,
            UUID stockCountId,
            UUID productVariantId,
            UUID batchId,
            BigDecimal expectedQuantity
    ) {
        assignCompanyId(companyId);
        this.stockCountId = Objects.requireNonNull(stockCountId, "stockCountId is required");
        this.productVariantId = Objects.requireNonNull(productVariantId, "productVariantId is required");
        this.batchId = batchId;
        this.expectedQuantity = MoneyConstants.normalizeStorageAmount(expectedQuantity);
        this.adjustmentApplied = false;
    }

    public void recordCount(BigDecimal rawCountedQuantity, String varianceReason, boolean adjustmentApplied, UUID movementId) {
        if (rawCountedQuantity == null || rawCountedQuantity.compareTo(BigDecimal.ZERO) < 0) {
            throw new BusinessRuleException("INVALID_COUNT_QUANTITY", "Counted quantity must not be negative");
        }
        this.countedQuantity = MoneyConstants.normalizeStorageAmount(rawCountedQuantity);
        this.discrepancyQuantity = MoneyConstants.normalizeStorageAmount(this.countedQuantity.subtract(this.expectedQuantity));
        this.varianceReason = varianceReason;
        this.adjustmentApplied = adjustmentApplied;
        this.movementId = movementId;
    }

    public UUID getStockCountId() {
        return stockCountId;
    }

    public UUID getProductVariantId() {
        return productVariantId;
    }

    public UUID getBatchId() {
        return batchId;
    }

    public BigDecimal getExpectedQuantity() {
        return expectedQuantity;
    }

    public BigDecimal getCountedQuantity() {
        return countedQuantity;
    }

    public BigDecimal getDiscrepancyQuantity() {
        return discrepancyQuantity;
    }

    public String getVarianceReason() {
        return varianceReason;
    }

    public boolean isAdjustmentApplied() {
        return adjustmentApplied;
    }

    public UUID getMovementId() {
        return movementId;
    }
}

