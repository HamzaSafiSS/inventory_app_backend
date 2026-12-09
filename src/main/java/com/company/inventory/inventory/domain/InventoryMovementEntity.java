package com.company.inventory.inventory.domain;

import com.company.inventory.common.domain.AppendOnlyEntity;
import com.company.inventory.common.domain.MoneyConstants;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "inventory_movements")
public class InventoryMovementEntity extends AppendOnlyEntity {

    @Column(name = "company_id", nullable = false, updatable = false)
    private UUID companyId;

    @Column(name = "warehouse_id", nullable = false, updatable = false)
    private UUID warehouseId;

    @Column(name = "product_variant_id", nullable = false, updatable = false)
    private UUID productVariantId;

    @Enumerated(EnumType.STRING)
    @Column(name = "movement_type", nullable = false, updatable = false, length = 40)
    private MovementType movementType;

    @Column(
            name = "quantity",
            nullable = false,
            updatable = false,
            precision = MoneyConstants.DATABASE_PRECISION,
            scale = MoneyConstants.DATABASE_SCALE
    )
    private BigDecimal quantity;

    @Column(
            name = "balance_before_on_hand",
            nullable = false,
            updatable = false,
            precision = MoneyConstants.DATABASE_PRECISION,
            scale = MoneyConstants.DATABASE_SCALE
    )
    private BigDecimal balanceBeforeOnHand;

    @Column(
            name = "balance_after_on_hand",
            nullable = false,
            updatable = false,
            precision = MoneyConstants.DATABASE_PRECISION,
            scale = MoneyConstants.DATABASE_SCALE
    )
    private BigDecimal balanceAfterOnHand;

    @Column(
            name = "reserved_before",
            nullable = false,
            updatable = false,
            precision = MoneyConstants.DATABASE_PRECISION,
            scale = MoneyConstants.DATABASE_SCALE
    )
    private BigDecimal reservedBefore;

    @Column(
            name = "reserved_after",
            nullable = false,
            updatable = false,
            precision = MoneyConstants.DATABASE_PRECISION,
            scale = MoneyConstants.DATABASE_SCALE
    )
    private BigDecimal reservedAfter;

    @Column(
            name = "unit_cost",
            updatable = false,
            precision = MoneyConstants.DATABASE_PRECISION,
            scale = MoneyConstants.DATABASE_SCALE
    )
    private BigDecimal unitCost;

    @Column(
            name = "total_cost",
            updatable = false,
            precision = MoneyConstants.DATABASE_PRECISION,
            scale = MoneyConstants.DATABASE_SCALE
    )
    private BigDecimal totalCost;

    @Column(name = "currency", nullable = false, updatable = false, length = 3)
    private String currency;

    @Column(name = "batch_id", updatable = false)
    private UUID batchId;

    @Column(name = "batch_number", updatable = false, length = 100)
    private String batchNumber;

    @Column(name = "expiry_date", updatable = false)
    private LocalDate expiryDate;

    @Column(name = "serial_numbers_json", updatable = false, columnDefinition = "TEXT")
    private String serialNumbersJson;

    @Column(name = "reference_type", nullable = false, updatable = false, length = 50)
    private String referenceType;

    @Column(name = "reference_id", updatable = false)
    private UUID referenceId;

    @Column(name = "reference_code", updatable = false, length = 100)
    private String referenceCode;

    @Column(name = "reason", updatable = false, columnDefinition = "TEXT")
    private String reason;

    @Column(name = "actor_user_id", updatable = false)
    private UUID actorUserId;

    @Column(name = "actor_type", updatable = false, length = 30)
    private String actorType;

    @Column(name = "occurred_at", nullable = false, updatable = false)
    private Instant occurredAt;

    protected InventoryMovementEntity() {
    }

    public InventoryMovementEntity(
            UUID companyId,
            UUID warehouseId,
            UUID productVariantId,
            MovementType movementType,
            BigDecimal quantity,
            BigDecimal balanceBeforeOnHand,
            BigDecimal balanceAfterOnHand,
            BigDecimal reservedBefore,
            BigDecimal reservedAfter,
            BigDecimal unitCost,
            BigDecimal totalCost,
            String currency,
            UUID batchId,
            String batchNumber,
            LocalDate expiryDate,
            String serialNumbersJson,
            String referenceType,
            UUID referenceId,
            String referenceCode,
            String reason,
            UUID actorUserId,
            String actorType,
            Instant occurredAt
    ) {
        this.companyId = Objects.requireNonNull(companyId, "companyId is required");
        this.warehouseId = Objects.requireNonNull(warehouseId, "warehouseId is required");
        this.productVariantId = Objects.requireNonNull(productVariantId, "productVariantId is required");
        this.movementType = Objects.requireNonNull(movementType, "movementType is required");
        this.quantity = MoneyConstants.normalizeStorageAmount(Objects.requireNonNull(quantity, "quantity is required"));
        this.balanceBeforeOnHand = MoneyConstants.normalizeStorageAmount(balanceBeforeOnHand);
        this.balanceAfterOnHand = MoneyConstants.normalizeStorageAmount(balanceAfterOnHand);
        this.reservedBefore = MoneyConstants.normalizeStorageAmount(reservedBefore);
        this.reservedAfter = MoneyConstants.normalizeStorageAmount(reservedAfter);
        this.unitCost = MoneyConstants.normalizeStorageAmount(unitCost);
        this.totalCost = MoneyConstants.normalizeStorageAmount(totalCost);
        this.currency = currency != null && !currency.isBlank() ? currency : MoneyConstants.DEFAULT_CURRENCY_CODE;
        this.batchId = batchId;
        this.batchNumber = batchNumber;
        this.expiryDate = expiryDate;
        this.serialNumbersJson = serialNumbersJson;
        this.referenceType = Objects.requireNonNull(referenceType, "referenceType is required");
        this.referenceId = referenceId;
        this.referenceCode = referenceCode;
        this.reason = reason;
        this.actorUserId = actorUserId;
        this.actorType = actorType;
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

    public MovementType getMovementType() {
        return movementType;
    }

    public BigDecimal getQuantity() {
        return quantity;
    }

    public BigDecimal getBalanceBeforeOnHand() {
        return balanceBeforeOnHand;
    }

    public BigDecimal getBalanceAfterOnHand() {
        return balanceAfterOnHand;
    }

    public BigDecimal getReservedBefore() {
        return reservedBefore;
    }

    public BigDecimal getReservedAfter() {
        return reservedAfter;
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

    public UUID getBatchId() {
        return batchId;
    }

    public String getBatchNumber() {
        return batchNumber;
    }

    public LocalDate getExpiryDate() {
        return expiryDate;
    }

    public String getSerialNumbersJson() {
        return serialNumbersJson;
    }

    public String getReferenceType() {
        return referenceType;
    }

    public UUID getReferenceId() {
        return referenceId;
    }

    public String getReferenceCode() {
        return referenceCode;
    }

    public String getReason() {
        return reason;
    }

    public UUID getActorUserId() {
        return actorUserId;
    }

    public String getActorType() {
        return actorType;
    }

    public Instant getOccurredAt() {
        return occurredAt;
    }
}

