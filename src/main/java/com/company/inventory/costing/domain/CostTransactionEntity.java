package com.company.inventory.costing.domain;

import com.company.inventory.common.domain.AppendOnlyEntity;
import com.company.inventory.common.domain.MoneyConstants;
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
@Table(name = "cost_transactions")
public class CostTransactionEntity extends AppendOnlyEntity {

    @Column(name = "company_id", nullable = false, updatable = false)
    private UUID companyId;

    @Column(name = "warehouse_id", nullable = false, updatable = false)
    private UUID warehouseId;

    @Column(name = "product_variant_id", nullable = false, updatable = false)
    private UUID productVariantId;

    @Column(name = "cost_layer_id", nullable = false, updatable = false)
    private UUID costLayerId;

    @Column(name = "inventory_movement_id", updatable = false)
    private UUID inventoryMovementId;

    @Enumerated(EnumType.STRING)
    @Column(name = "transaction_type", nullable = false, updatable = false, length = 40)
    private CostTransactionType transactionType;

    @Column(
            name = "quantity",
            nullable = false,
            updatable = false,
            precision = MoneyConstants.DATABASE_PRECISION,
            scale = MoneyConstants.DATABASE_SCALE
    )
    private BigDecimal quantity;

    @Column(
            name = "unit_cost",
            nullable = false,
            updatable = false,
            precision = MoneyConstants.DATABASE_PRECISION,
            scale = MoneyConstants.DATABASE_SCALE
    )
    private BigDecimal unitCost;

    @Column(
            name = "total_cost",
            nullable = false,
            updatable = false,
            precision = MoneyConstants.DATABASE_PRECISION,
            scale = MoneyConstants.DATABASE_SCALE
    )
    private BigDecimal totalCost;

    @Column(name = "currency", nullable = false, updatable = false, length = 3)
    private String currency;

    @Column(name = "reference_type", updatable = false, length = 50)
    private String referenceType;

    @Column(name = "reference_id", updatable = false)
    private UUID referenceId;

    @Column(name = "occurred_at", nullable = false, updatable = false)
    private Instant occurredAt;

    protected CostTransactionEntity() {
    }

    public CostTransactionEntity(
            UUID companyId,
            UUID warehouseId,
            UUID productVariantId,
            UUID costLayerId,
            UUID inventoryMovementId,
            CostTransactionType transactionType,
            BigDecimal quantity,
            BigDecimal unitCost,
            String currency,
            String referenceType,
            UUID referenceId,
            Instant occurredAt
    ) {
        this.companyId = Objects.requireNonNull(companyId, "companyId is required");
        this.warehouseId = Objects.requireNonNull(warehouseId, "warehouseId is required");
        this.productVariantId = Objects.requireNonNull(productVariantId, "productVariantId is required");
        this.costLayerId = Objects.requireNonNull(costLayerId, "costLayerId is required");
        this.inventoryMovementId = inventoryMovementId;
        this.transactionType = Objects.requireNonNull(transactionType, "transactionType is required");
        this.quantity = MoneyConstants.normalizeStorageAmount(Objects.requireNonNull(quantity, "quantity is required"));
        this.unitCost = MoneyConstants.normalizeStorageAmount(Objects.requireNonNull(unitCost, "unitCost is required"));
        this.totalCost = MoneyConstants.normalizeStorageAmount(this.quantity.multiply(this.unitCost));
        this.currency = currency != null && !currency.isBlank() ? currency : MoneyConstants.DEFAULT_CURRENCY_CODE;
        this.referenceType = referenceType;
        this.referenceId = referenceId;
        this.occurredAt = occurredAt != null ? occurredAt : Instant.now();
    }

    public UUID getCompanyId() {
        return companyId;
    }

    public UUID getWarehouseId() {
        return warehouseId;
    }

    public UUID getProductVariantId() {
        return productVariantId;
    }

    public UUID getCostLayerId() {
        return costLayerId;
    }

    public UUID getInventoryMovementId() {
        return inventoryMovementId;
    }

    public CostTransactionType getTransactionType() {
        return transactionType;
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

    public String getReferenceType() {
        return referenceType;
    }

    public UUID getReferenceId() {
        return referenceId;
    }

    public Instant getOccurredAt() {
        return occurredAt;
    }
}

