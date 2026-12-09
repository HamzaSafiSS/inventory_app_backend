package com.company.inventory.inventory.domain;

import com.company.inventory.common.domain.MoneyConstants;
import com.company.inventory.common.domain.TenantScopedEntity;
import com.company.inventory.common.exception.BusinessRuleException;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "inventory_batches")
public class InventoryBatchEntity extends TenantScopedEntity {

    @Column(name = "warehouse_id", nullable = false)
    private UUID warehouseId;

    @Column(name = "product_variant_id", nullable = false)
    private UUID productVariantId;

    @Column(name = "batch_number", nullable = false, length = 100)
    private String batchNumber;

    @Column(name = "manufacture_date")
    private LocalDate manufactureDate;

    @Column(name = "expiry_date")
    private LocalDate expiryDate;

    @Column(
            name = "on_hand_quantity",
            nullable = false,
            precision = MoneyConstants.DATABASE_PRECISION,
            scale = MoneyConstants.DATABASE_SCALE
    )
    private BigDecimal onHandQuantity;

    @Column(
            name = "reserved_quantity",
            nullable = false,
            precision = MoneyConstants.DATABASE_PRECISION,
            scale = MoneyConstants.DATABASE_SCALE
    )
    private BigDecimal reservedQuantity;

    @Column(
            name = "damaged_quantity",
            nullable = false,
            precision = MoneyConstants.DATABASE_PRECISION,
            scale = MoneyConstants.DATABASE_SCALE
    )
    private BigDecimal damagedQuantity;

    @Column(
            name = "quarantined_quantity",
            nullable = false,
            precision = MoneyConstants.DATABASE_PRECISION,
            scale = MoneyConstants.DATABASE_SCALE
    )
    private BigDecimal quarantinedQuantity;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private BatchStatus status;

    protected InventoryBatchEntity() {
    }

    public InventoryBatchEntity(
            UUID companyId,
            UUID warehouseId,
            UUID productVariantId,
            String batchNumber,
            LocalDate manufactureDate,
            LocalDate expiryDate
    ) {
        assignCompanyId(companyId);
        this.warehouseId = Objects.requireNonNull(warehouseId, "warehouseId is required");
        this.productVariantId = Objects.requireNonNull(productVariantId, "productVariantId is required");
        this.batchNumber = Objects.requireNonNull(batchNumber, "batchNumber is required").trim();
        this.manufactureDate = manufactureDate;
        this.expiryDate = expiryDate;
        BigDecimal zero = MoneyConstants.normalizeStorageAmount(BigDecimal.ZERO);
        this.onHandQuantity = zero;
        this.reservedQuantity = zero;
        this.damagedQuantity = zero;
        this.quarantinedQuantity = zero;
        this.status = BatchStatus.ACTIVE;
    }

    public void increaseOnHand(BigDecimal rawQty, LocalDate today) {
        BigDecimal qty = requirePositive(rawQty);
        this.onHandQuantity = norm(this.onHandQuantity.add(qty));
        refreshStatus(today);
    }

    public void decreaseEligibleOnHand(BigDecimal rawQty, LocalDate today) {
        BigDecimal qty = requirePositive(rawQty);
        BigDecimal avail = availableQuantity(today);
        if (avail.compareTo(qty) < 0) {
            throw new BusinessRuleException(
                    "INSUFFICIENT_BATCH_STOCK",
                    "Insufficient available stock in batch " + batchNumber
            );
        }
        this.onHandQuantity = norm(this.onHandQuantity.subtract(qty));
        refreshStatus(today);
    }

    public void dispatchReservedOrAvailable(BigDecimal rawQty, BigDecimal rawFromReserved, LocalDate today) {
        BigDecimal qty = requirePositive(rawQty);
        BigDecimal fromReserved = norm(rawFromReserved != null ? rawFromReserved : BigDecimal.ZERO);
        if (fromReserved.compareTo(this.reservedQuantity) > 0) {
            throw new BusinessRuleException("INSUFFICIENT_BATCH_RESERVED_STOCK", "Batch reserved stock insufficient");
        }
        BigDecimal unreserved = norm(qty.subtract(fromReserved));
        if (availableQuantity(today).compareTo(unreserved) < 0) {
            throw new BusinessRuleException(
                    "INSUFFICIENT_BATCH_STOCK",
                    "Insufficient eligible stock in batch " + batchNumber
            );
        }
        this.reservedQuantity = norm(this.reservedQuantity.subtract(fromReserved));
        this.onHandQuantity = norm(this.onHandQuantity.subtract(qty));
        refreshStatus(today);
    }

    public void reserve(BigDecimal rawQty, LocalDate today) {
        BigDecimal qty = requirePositive(rawQty);
        if (availableQuantity(today).compareTo(qty) < 0) {
            throw new BusinessRuleException(
                    "INSUFFICIENT_BATCH_STOCK",
                    "Insufficient available stock in batch " + batchNumber + " (expiry: " + expiryDate + ")"
            );
        }
        this.reservedQuantity = norm(this.reservedQuantity.add(qty));
    }

    public void releaseReservation(BigDecimal rawQty) {
        BigDecimal qty = requirePositive(rawQty);
        if (this.reservedQuantity.compareTo(qty) < 0) {
            throw new BusinessRuleException("INVALID_RESERVATION_RELEASE", "Batch reserved quantity is less than " + qty);
        }
        this.reservedQuantity = norm(this.reservedQuantity.subtract(qty));
    }

    public void markDamaged(BigDecimal rawQty, LocalDate today) {
        BigDecimal qty = requirePositive(rawQty);
        if (availableQuantity(today).compareTo(qty) < 0) {
            throw new BusinessRuleException("INSUFFICIENT_BATCH_STOCK", "Insufficient available stock in batch " + batchNumber);
        }
        this.damagedQuantity = norm(this.damagedQuantity.add(qty));
    }

    public void markQuarantined(BigDecimal rawQty, LocalDate today) {
        BigDecimal qty = requirePositive(rawQty);
        if (availableQuantity(today).compareTo(qty) < 0) {
            throw new BusinessRuleException("INSUFFICIENT_BATCH_STOCK", "Insufficient available stock in batch " + batchNumber);
        }
        this.quarantinedQuantity = norm(this.quarantinedQuantity.add(qty));
    }

    public void restoreFromDamaged(BigDecimal rawQty, LocalDate today) {
        BigDecimal qty = requirePositive(rawQty);
        if (this.damagedQuantity.compareTo(qty) < 0) {
            throw new BusinessRuleException("INSUFFICIENT_DAMAGED_STOCK", "Batch damaged quantity is less than " + qty);
        }
        this.damagedQuantity = norm(this.damagedQuantity.subtract(qty));
        refreshStatus(today);
    }

    public void restoreFromQuarantined(BigDecimal rawQty, LocalDate today) {
        BigDecimal qty = requirePositive(rawQty);
        if (this.quarantinedQuantity.compareTo(qty) < 0) {
            throw new BusinessRuleException("INSUFFICIENT_QUARANTINED_STOCK", "Batch quarantined quantity is less than " + qty);
        }
        this.quarantinedQuantity = norm(this.quarantinedQuantity.subtract(qty));
        refreshStatus(today);
    }

    public void decreaseDamaged(BigDecimal rawQty, LocalDate today) {
        BigDecimal qty = requirePositive(rawQty);
        if (this.damagedQuantity.compareTo(qty) < 0) {
            throw new BusinessRuleException("INSUFFICIENT_DAMAGED_STOCK", "Batch damaged quantity is less than " + qty);
        }
        this.damagedQuantity = norm(this.damagedQuantity.subtract(qty));
        this.onHandQuantity = norm(this.onHandQuantity.subtract(qty));
        refreshStatus(today);
    }

    public void decreaseQuarantined(BigDecimal rawQty, LocalDate today) {
        BigDecimal qty = requirePositive(rawQty);
        if (this.quarantinedQuantity.compareTo(qty) < 0) {
            throw new BusinessRuleException("INSUFFICIENT_QUARANTINED_STOCK", "Batch quarantined quantity is less than " + qty);
        }
        this.quarantinedQuantity = norm(this.quarantinedQuantity.subtract(qty));
        this.onHandQuantity = norm(this.onHandQuantity.subtract(qty));
        refreshStatus(today);
    }

    public void addDamagedOnReceipt(BigDecimal rawDmgQty, LocalDate today) {
        BigDecimal dmg = requirePositive(rawDmgQty);
        this.onHandQuantity = norm(this.onHandQuantity.add(dmg));
        this.damagedQuantity = norm(this.damagedQuantity.add(dmg));
        refreshStatus(today);
    }

    public void receiveInspected(
            BigDecimal acceptedQtyRaw,
            BigDecimal damagedQtyRaw,
            BigDecimal quarantinedQtyRaw,
            LocalDate today
    ) {
        BigDecimal acceptedQty = norm(acceptedQtyRaw != null ? acceptedQtyRaw : BigDecimal.ZERO);
        BigDecimal dmgQty = norm(damagedQtyRaw != null ? damagedQtyRaw : BigDecimal.ZERO);
        BigDecimal quarQty = norm(quarantinedQtyRaw != null ? quarantinedQtyRaw : BigDecimal.ZERO);
        if (acceptedQty.compareTo(BigDecimal.ZERO) < 0
                || dmgQty.compareTo(BigDecimal.ZERO) < 0
                || quarQty.compareTo(BigDecimal.ZERO) < 0) {
            throw new BusinessRuleException("INVALID_QUANTITY", "Batch receipt quantities must not be negative");
        }
        BigDecimal totalAdded = norm(acceptedQty.add(dmgQty).add(quarQty));
        if (totalAdded.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessRuleException("INVALID_QUANTITY", "Batch receipt total must be greater than zero");
        }
        this.onHandQuantity = norm(this.onHandQuantity.add(totalAdded));
        this.damagedQuantity = norm(this.damagedQuantity.add(dmgQty));
        this.quarantinedQuantity = norm(this.quarantinedQuantity.add(quarQty));
        refreshStatus(today);
    }

    public boolean isExpired(LocalDate today) {
        return expiryDate != null && expiryDate.isBefore(today);
    }

    public BigDecimal nonDamagedNonQuarantinedOnHand() {
        return norm(onHandQuantity.subtract(damagedQuantity).subtract(quarantinedQuantity).max(BigDecimal.ZERO));
    }

    public BigDecimal eligibleOnHand(LocalDate today) {
        if (status == BatchStatus.QUARANTINED || status == BatchStatus.EXPIRED || isExpired(today)) {
            return norm(BigDecimal.ZERO);
        }
        return nonDamagedNonQuarantinedOnHand();
    }

    public BigDecimal expiredQuantity(LocalDate today) {
        if (status == BatchStatus.EXPIRED || isExpired(today)) {
            return nonDamagedNonQuarantinedOnHand();
        }
        return norm(BigDecimal.ZERO);
    }

    public BigDecimal availableQuantity(LocalDate today) {
        return norm(eligibleOnHand(today).subtract(reservedQuantity).max(BigDecimal.ZERO));
    }

    public void refreshStatus(LocalDate today) {
        if (this.onHandQuantity.compareTo(BigDecimal.ZERO) == 0) {
            this.status = BatchStatus.DEPLETED;
        } else if (isExpired(today)) {
            this.status = BatchStatus.EXPIRED;
        } else if (this.quarantinedQuantity.compareTo(this.onHandQuantity) == 0) {
            this.status = BatchStatus.QUARANTINED;
        } else {
            this.status = BatchStatus.ACTIVE;
        }
    }

    public void updateDatesIfMissing(LocalDate manufactureDate, LocalDate expiryDate) {
        if (this.manufactureDate == null && manufactureDate != null) {
            this.manufactureDate = manufactureDate;
        }
        if (this.expiryDate == null && expiryDate != null) {
            this.expiryDate = expiryDate;
        }
    }

    private BigDecimal requirePositive(BigDecimal qty) {
        if (qty == null || qty.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessRuleException("INVALID_QUANTITY", "Quantity must be greater than zero");
        }
        return norm(qty);
    }

    private BigDecimal norm(BigDecimal value) {
        return MoneyConstants.normalizeStorageAmount(value);
    }

    public UUID getWarehouseId() {
        return warehouseId;
    }

    public UUID getProductVariantId() {
        return productVariantId;
    }

    public String getBatchNumber() {
        return batchNumber;
    }

    public LocalDate getManufactureDate() {
        return manufactureDate;
    }

    public LocalDate getExpiryDate() {
        return expiryDate;
    }

    public BigDecimal getOnHandQuantity() {
        return onHandQuantity;
    }

    public BigDecimal getReservedQuantity() {
        return reservedQuantity;
    }

    public BigDecimal getDamagedQuantity() {
        return damagedQuantity;
    }

    public BigDecimal getQuarantinedQuantity() {
        return quarantinedQuantity;
    }

    public BatchStatus getStatus() {
        return status;
    }
}
