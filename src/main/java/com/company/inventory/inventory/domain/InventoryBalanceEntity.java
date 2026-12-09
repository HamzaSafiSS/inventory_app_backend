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
@Table(name = "inventory_balances")
public class InventoryBalanceEntity extends TenantScopedEntity {

    @Column(name = "warehouse_id", nullable = false)
    private UUID warehouseId;

    @Column(name = "product_variant_id", nullable = false)
    private UUID productVariantId;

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

    @Column(
            name = "in_transit_quantity",
            nullable = false,
            precision = MoneyConstants.DATABASE_PRECISION,
            scale = MoneyConstants.DATABASE_SCALE
    )
    private BigDecimal inTransitQuantity;

    protected InventoryBalanceEntity() {
    }

    public InventoryBalanceEntity(UUID companyId, UUID warehouseId, UUID productVariantId) {
        assignCompanyId(companyId);
        this.warehouseId = Objects.requireNonNull(warehouseId, "warehouseId is required");
        this.productVariantId = Objects.requireNonNull(productVariantId, "productVariantId is required");
        BigDecimal zero = MoneyConstants.normalizeStorageAmount(BigDecimal.ZERO);
        this.onHandQuantity = zero;
        this.reservedQuantity = zero;
        this.damagedQuantity = zero;
        this.quarantinedQuantity = zero;
        this.inTransitQuantity = zero;
    }

    public void increaseOnHand(BigDecimal rawQty) {
        BigDecimal qty = requirePositive(rawQty);
        this.onHandQuantity = norm(this.onHandQuantity.add(qty));
    }

    public void receiveInspected(BigDecimal acceptedQtyRaw, BigDecimal damagedQtyRaw, BigDecimal quarantinedQtyRaw) {
        BigDecimal acceptedQty = normNonNegative(acceptedQtyRaw, "acceptedQuantity");
        BigDecimal dmgQty = normNonNegative(damagedQtyRaw, "damagedQuantity");
        BigDecimal quarQty = normNonNegative(quarantinedQtyRaw, "quarantinedQuantity");
        BigDecimal totalAdded = norm(acceptedQty.add(dmgQty).add(quarQty));
        if (totalAdded.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessRuleException("INVALID_QUANTITY", "Total received stock quantity must be greater than zero");
        }
        this.onHandQuantity = norm(this.onHandQuantity.add(totalAdded));
        this.damagedQuantity = norm(this.damagedQuantity.add(dmgQty));
        this.quarantinedQuantity = norm(this.quarantinedQuantity.add(quarQty));
    }

    public void decreaseEligibleOnHand(BigDecimal rawQty, BigDecimal nonExpiredEligible) {
        BigDecimal qty = requirePositive(rawQty);
        BigDecimal available = availableFromEligible(nonExpiredEligible);
        if (available.compareTo(qty) < 0) {
            throw new BusinessRuleException(
                    "INSUFFICIENT_AVAILABLE_STOCK",
                    "Insufficient available stock in warehouse " + warehouseId + " for variant " + productVariantId
            );
        }
        this.onHandQuantity = norm(this.onHandQuantity.subtract(qty));
    }

    public void dispatchWithReservation(BigDecimal rawQty, BigDecimal rawFromReserved, BigDecimal nonExpiredEligible) {
        BigDecimal qty = requirePositive(rawQty);
        BigDecimal fromReserved = norm(rawFromReserved != null ? rawFromReserved : BigDecimal.ZERO);
        if (fromReserved.compareTo(BigDecimal.ZERO) < 0 || fromReserved.compareTo(qty) > 0) {
            throw new BusinessRuleException("INVALID_DISPATCH_RESERVATION", "Invalid reserved quantity for dispatch");
        }
        if (fromReserved.compareTo(this.reservedQuantity) > 0) {
            throw new BusinessRuleException("INSUFFICIENT_RESERVED_STOCK", "Reserved quantity is insufficient");
        }
        BigDecimal unreservedQty = norm(qty.subtract(fromReserved));
        BigDecimal freeAvailable = availableFromEligible(nonExpiredEligible);
        if (freeAvailable.compareTo(unreservedQty) < 0) {
            throw new BusinessRuleException(
                    "INSUFFICIENT_AVAILABLE_STOCK",
                    "Insufficient available stock for unreserved dispatch portion"
            );
        }
        if (nonExpiredEligible.compareTo(qty) < 0) {
            throw new BusinessRuleException(
                    "INSUFFICIENT_ELIGIBLE_STOCK",
                    "Eligible non-expired stock is insufficient for dispatch"
            );
        }
        this.reservedQuantity = norm(this.reservedQuantity.subtract(fromReserved));
        this.onHandQuantity = norm(this.onHandQuantity.subtract(qty));
    }

    public void reserve(BigDecimal rawQty, BigDecimal nonExpiredEligible) {
        BigDecimal qty = requirePositive(rawQty);
        BigDecimal available = availableFromEligible(nonExpiredEligible);
        if (available.compareTo(qty) < 0) {
            throw new BusinessRuleException(
                    "INSUFFICIENT_AVAILABLE_STOCK",
                    "Insufficient available stock to reserve " + qty + " (available: " + available + ")"
            );
        }
        this.reservedQuantity = norm(this.reservedQuantity.add(qty));
    }

    public void releaseReservation(BigDecimal rawQty) {
        BigDecimal qty = requirePositive(rawQty);
        if (this.reservedQuantity.compareTo(qty) < 0) {
            throw new BusinessRuleException(
                    "INVALID_RESERVATION_RELEASE",
                    "Cannot release " + qty + " when only " + this.reservedQuantity + " is reserved"
            );
        }
        this.reservedQuantity = norm(this.reservedQuantity.subtract(qty));
    }

    public void markDamaged(BigDecimal rawQty, BigDecimal nonExpiredEligible) {
        BigDecimal qty = requirePositive(rawQty);
        BigDecimal available = availableFromEligible(nonExpiredEligible);
        if (available.compareTo(qty) < 0) {
            throw new BusinessRuleException(
                    "INSUFFICIENT_AVAILABLE_STOCK",
                    "Cannot mark " + qty + " damaged; only " + available + " available"
            );
        }
        this.damagedQuantity = norm(this.damagedQuantity.add(qty));
    }

    public void markQuarantined(BigDecimal rawQty, BigDecimal nonExpiredEligible) {
        BigDecimal qty = requirePositive(rawQty);
        BigDecimal available = availableFromEligible(nonExpiredEligible);
        if (available.compareTo(qty) < 0) {
            throw new BusinessRuleException(
                    "INSUFFICIENT_AVAILABLE_STOCK",
                    "Cannot quarantine " + qty + "; only " + available + " available"
            );
        }
        this.quarantinedQuantity = norm(this.quarantinedQuantity.add(qty));
    }

    public void restoreFromIneligible(BigDecimal rawQty, boolean fromDamaged, boolean fromQuarantined) {
        BigDecimal qty = requirePositive(rawQty);
        if (fromDamaged) {
            if (this.damagedQuantity.compareTo(qty) < 0) {
                throw new BusinessRuleException("INSUFFICIENT_DAMAGED_STOCK", "Damaged stock is less than " + qty);
            }
            this.damagedQuantity = norm(this.damagedQuantity.subtract(qty));
        } else if (fromQuarantined) {
            if (this.quarantinedQuantity.compareTo(qty) < 0) {
                throw new BusinessRuleException("INSUFFICIENT_QUARANTINED_STOCK", "Quarantined stock is less than " + qty);
            }
            this.quarantinedQuantity = norm(this.quarantinedQuantity.subtract(qty));
        }
    }

    public void decreaseDamaged(BigDecimal rawQty) {
        BigDecimal qty = requirePositive(rawQty);
        if (this.damagedQuantity.compareTo(qty) < 0) {
            throw new BusinessRuleException("INSUFFICIENT_DAMAGED_STOCK", "Damaged stock is less than " + qty);
        }
        this.damagedQuantity = norm(this.damagedQuantity.subtract(qty));
        this.onHandQuantity = norm(this.onHandQuantity.subtract(qty));
    }

    public void decreaseQuarantined(BigDecimal rawQty) {
        BigDecimal qty = requirePositive(rawQty);
        if (this.quarantinedQuantity.compareTo(qty) < 0) {
            throw new BusinessRuleException("INSUFFICIENT_QUARANTINED_STOCK", "Quarantined stock is less than " + qty);
        }
        this.quarantinedQuantity = norm(this.quarantinedQuantity.subtract(qty));
        this.onHandQuantity = norm(this.onHandQuantity.subtract(qty));
    }

    public void addInTransit(BigDecimal rawQty) {
        BigDecimal qty = requirePositive(rawQty);
        this.inTransitQuantity = norm(this.inTransitQuantity.add(qty));
    }

    public void receiveFromInTransit(BigDecimal goodQtyRaw, BigDecimal damagedQtyRaw, BigDecimal lostQtyRaw) {
        BigDecimal goodQty = norm(goodQtyRaw != null ? goodQtyRaw : BigDecimal.ZERO);
        BigDecimal dmgQty = norm(damagedQtyRaw != null ? damagedQtyRaw : BigDecimal.ZERO);
        BigDecimal lostQty = norm(lostQtyRaw != null ? lostQtyRaw : BigDecimal.ZERO);
        if (goodQty.compareTo(BigDecimal.ZERO) < 0
                || dmgQty.compareTo(BigDecimal.ZERO) < 0
                || lostQty.compareTo(BigDecimal.ZERO) < 0) {
            throw new BusinessRuleException("INVALID_RECEIPT_QUANTITY", "Receipt quantities must not be negative");
        }
        BigDecimal totalSettled = norm(goodQty.add(dmgQty).add(lostQty));
        if (totalSettled.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessRuleException("INVALID_RECEIPT_QUANTITY", "Total received/discrepancy quantity must be positive");
        }
        if (this.inTransitQuantity.compareTo(totalSettled) < 0) {
            throw new BusinessRuleException(
                    "IN_TRANSIT_QUANTITY_EXCEEDED",
                    "Receipt settles " + totalSettled + " but only " + this.inTransitQuantity + " is in transit"
            );
        }
        this.inTransitQuantity = norm(this.inTransitQuantity.subtract(totalSettled));
        this.onHandQuantity = norm(this.onHandQuantity.add(goodQty).add(dmgQty));
        this.damagedQuantity = norm(this.damagedQuantity.add(dmgQty));
    }

    public BigDecimal nonDamagedNonQuarantinedOnHand() {
        BigDecimal result = this.onHandQuantity.subtract(this.damagedQuantity).subtract(this.quarantinedQuantity);
        return norm(result.max(BigDecimal.ZERO));
    }

    public BigDecimal availableFromEligible(BigDecimal nonExpiredEligible) {
        BigDecimal cappedEligible = nonExpiredEligible.min(nonDamagedNonQuarantinedOnHand());
        return norm(cappedEligible.subtract(this.reservedQuantity).max(BigDecimal.ZERO));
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

    private BigDecimal normNonNegative(BigDecimal value, String fieldName) {
        BigDecimal normalized = norm(value != null ? value : BigDecimal.ZERO);
        if (normalized.compareTo(BigDecimal.ZERO) < 0) {
            throw new BusinessRuleException("INVALID_QUANTITY", fieldName + " must not be negative");
        }
        return normalized;
    }

    public UUID getWarehouseId() {
        return warehouseId;
    }

    public UUID getProductVariantId() {
        return productVariantId;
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

    public BigDecimal getInTransitQuantity() {
        return inTransitQuantity;
    }
}

