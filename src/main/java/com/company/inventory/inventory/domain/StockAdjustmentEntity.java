package com.company.inventory.inventory.domain;

import com.company.inventory.common.domain.MoneyConstants;
import com.company.inventory.common.domain.TenantScopedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "stock_adjustments")
public class StockAdjustmentEntity extends TenantScopedEntity {

    @Column(name = "warehouse_id", nullable = false)
    private UUID warehouseId;

    @Column(name = "product_variant_id", nullable = false)
    private UUID productVariantId;

    @Column(name = "batch_id")
    private UUID batchId;

    @Enumerated(EnumType.STRING)
    @Column(name = "adjustment_type", nullable = false, length = 40)
    private AdjustmentType adjustmentType;

    @Column(
            name = "quantity",
            nullable = false,
            precision = MoneyConstants.DATABASE_PRECISION,
            scale = MoneyConstants.DATABASE_SCALE
    )
    private BigDecimal quantity;

    @Column(
            name = "unit_cost",
            precision = MoneyConstants.DATABASE_PRECISION,
            scale = MoneyConstants.DATABASE_SCALE
    )
    private BigDecimal unitCost;

    @Column(
            name = "total_cost",
            precision = MoneyConstants.DATABASE_PRECISION,
            scale = MoneyConstants.DATABASE_SCALE
    )
    private BigDecimal totalCost;

    @Column(name = "currency", nullable = false, length = 3)
    private String currency;

    @Column(name = "reason_code", nullable = false, length = 60)
    private String reasonCode;

    @Column(name = "reason_notes", columnDefinition = "TEXT")
    private String reasonNotes;

    @Column(name = "reference_code", length = 100)
    private String referenceCode;

    @Column(name = "movement_id")
    private UUID movementId;

    @Column(name = "adjusted_by_user_id")
    private UUID adjustedByUserId;

    @Column(name = "adjusted_at", nullable = false)
    private Instant adjustedAt;

    protected StockAdjustmentEntity() {
    }

    public StockAdjustmentEntity(
            UUID companyId,
            UUID warehouseId,
            UUID productVariantId,
            UUID batchId,
            AdjustmentType adjustmentType,
            BigDecimal quantity,
            BigDecimal unitCost,
            BigDecimal totalCost,
            String currency,
            String reasonCode,
            String reasonNotes,
            String referenceCode,
            UUID movementId,
            UUID adjustedByUserId,
            Instant adjustedAt
    ) {
        assignCompanyId(companyId);
        this.warehouseId = Objects.requireNonNull(warehouseId, "warehouseId is required");
        this.productVariantId = Objects.requireNonNull(productVariantId, "productVariantId is required");
        this.batchId = batchId;
        this.adjustmentType = Objects.requireNonNull(adjustmentType, "adjustmentType is required");
        this.quantity = MoneyConstants.normalizeStorageAmount(quantity);
        this.unitCost = MoneyConstants.normalizeStorageAmount(unitCost);
        this.totalCost = MoneyConstants.normalizeStorageAmount(totalCost);
        this.currency = currency != null && !currency.isBlank() ? currency : MoneyConstants.DEFAULT_CURRENCY_CODE;
        this.reasonCode = Objects.requireNonNull(reasonCode, "reasonCode is required");
        this.reasonNotes = reasonNotes;
        this.referenceCode = referenceCode;
        this.movementId = movementId;
        this.adjustedByUserId = adjustedByUserId;
        this.adjustedAt = adjustedAt != null ? adjustedAt : Instant.now();
    }

    public UUID getWarehouseId() {
        return warehouseId;
    }

    public UUID getProductVariantId() {
        return productVariantId;
    }

    public UUID getBatchId() {
        return batchId;
    }

    public AdjustmentType getAdjustmentType() {
        return adjustmentType;
    }

    public BigDecimal getQuantity() {
        return quantity;
    }

    public BigDecimal getUnitCost() {
        return unitCost;
    }

    public BigDecimal getTotalCost() {
        return totalCost;
    }

    public String getCurrency() {
        return currency;
    }

    public String getReasonCode() {
        return reasonCode;
    }

    public String getReasonNotes() {
        return reasonNotes;
    }

    public String getReferenceCode() {
        return referenceCode;
    }

    public UUID getMovementId() {
        return movementId;
    }

    public UUID getAdjustedByUserId() {
        return adjustedByUserId;
    }

    public Instant getAdjustedAt() {
        return adjustedAt;
    }
}

