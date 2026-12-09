package com.company.inventory.costing.domain;

import com.company.inventory.common.domain.MoneyConstants;
import com.company.inventory.common.domain.TenantScopedEntity;
import com.company.inventory.common.exception.BusinessRuleException;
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
@Table(name = "fifo_cost_layers")
public class FifoCostLayerEntity extends TenantScopedEntity {

    @Column(name = "warehouse_id", nullable = false)
    private UUID warehouseId;

    @Column(name = "product_variant_id", nullable = false)
    private UUID productVariantId;

    @Column(name = "batch_id")
    private UUID batchId;

    @Enumerated(EnumType.STRING)
    @Column(name = "source_type", nullable = false, length = 40)
    private CostLayerSourceType sourceType;

    @Column(name = "source_reference_id")
    private UUID sourceReferenceId;

    @Column(name = "source_reference_code", length = 100)
    private String sourceReferenceCode;

    @Column(name = "origin_cost_layer_id")
    private UUID originCostLayerId;

    @Column(name = "parent_cost_layer_id")
    private UUID parentCostLayerId;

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
            name = "initial_quantity",
            nullable = false,
            precision = MoneyConstants.DATABASE_PRECISION,
            scale = MoneyConstants.DATABASE_SCALE
    )
    private BigDecimal initialQuantity;

    @Column(
            name = "remaining_quantity",
            nullable = false,
            precision = MoneyConstants.DATABASE_PRECISION,
            scale = MoneyConstants.DATABASE_SCALE
    )
    private BigDecimal remainingQuantity;

    @Column(name = "acquired_at", nullable = false)
    private Instant acquiredAt;

    @Column(name = "received_at", nullable = false)
    private Instant receivedAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private CostLayerStatus status;

    protected FifoCostLayerEntity() {
    }

    public FifoCostLayerEntity(
            UUID companyId,
            UUID warehouseId,
            UUID productVariantId,
            UUID batchId,
            CostLayerSourceType sourceType,
            UUID sourceReferenceId,
            String sourceReferenceCode,
            UUID originCostLayerId,
            UUID parentCostLayerId,
            BigDecimal unitCost,
            String currency,
            BigDecimal initialQuantity,
            Instant acquiredAt,
            Instant receivedAt
    ) {
        assignCompanyId(companyId);
        this.warehouseId = Objects.requireNonNull(warehouseId, "warehouseId is required");
        this.productVariantId = Objects.requireNonNull(productVariantId, "productVariantId is required");
        this.batchId = batchId;
        this.sourceType = Objects.requireNonNull(sourceType, "sourceType is required");
        this.sourceReferenceId = sourceReferenceId;
        this.sourceReferenceCode = sourceReferenceCode;
        this.originCostLayerId = originCostLayerId;
        this.parentCostLayerId = parentCostLayerId;
        if (unitCost == null || unitCost.compareTo(BigDecimal.ZERO) < 0) {
            throw new BusinessRuleException("INVALID_UNIT_COST", "Unit cost must not be negative");
        }
        if (initialQuantity == null || initialQuantity.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessRuleException("INVALID_LAYER_QUANTITY", "Cost layer initial quantity must be positive");
        }
        this.unitCost = MoneyConstants.normalizeStorageAmount(unitCost);
        this.currency = currency != null && !currency.isBlank() ? currency : MoneyConstants.DEFAULT_CURRENCY_CODE;
        this.initialQuantity = MoneyConstants.normalizeStorageAmount(initialQuantity);
        this.remainingQuantity = this.initialQuantity;
        Instant now = Instant.now();
        this.acquiredAt = acquiredAt != null ? acquiredAt : now;
        this.receivedAt = receivedAt != null ? receivedAt : now;
        this.status = CostLayerStatus.ACTIVE;
    }

    public BigDecimal consume(BigDecimal requested) {
        if (this.status != CostLayerStatus.ACTIVE || this.remainingQuantity.compareTo(BigDecimal.ZERO) <= 0) {
            return BigDecimal.ZERO;
        }
        BigDecimal normalizedRequest = MoneyConstants.normalizeStorageAmount(requested);
        BigDecimal taken = this.remainingQuantity.min(normalizedRequest);
        this.remainingQuantity = MoneyConstants.normalizeStorageAmount(this.remainingQuantity.subtract(taken));
        if (this.remainingQuantity.compareTo(BigDecimal.ZERO) == 0) {
            this.status = CostLayerStatus.DEPLETED;
        }
        return taken;
    }

    public UUID effectiveOriginLayerId() {
        return originCostLayerId != null ? originCostLayerId : getId();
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

    public CostLayerSourceType getSourceType() {
        return sourceType;
    }

    public UUID getSourceReferenceId() {
        return sourceReferenceId;
    }

    public String getSourceReferenceCode() {
        return sourceReferenceCode;
    }

    public UUID getOriginCostLayerId() {
        return originCostLayerId;
    }

    public UUID getParentCostLayerId() {
        return parentCostLayerId;
    }

    public BigDecimal getUnitCost() {
        return unitCost;
    }

    public String getCurrency() {
        return currency;
    }

    public BigDecimal getInitialQuantity() {
        return initialQuantity;
    }

    public BigDecimal getRemainingQuantity() {
        return remainingQuantity;
    }

    public Instant getAcquiredAt() {
        return acquiredAt;
    }

    public Instant getReceivedAt() {
        return receivedAt;
    }

    public CostLayerStatus getStatus() {
        return status;
    }
}

