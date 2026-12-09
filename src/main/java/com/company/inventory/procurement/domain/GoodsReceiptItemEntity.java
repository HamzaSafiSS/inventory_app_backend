package com.company.inventory.procurement.domain;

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
@Table(name = "goods_receipt_items")
public class GoodsReceiptItemEntity extends TenantScopedEntity {

    @Column(name = "goods_receipt_id", nullable = false)
    private UUID goodsReceiptId;

    @Column(name = "purchase_order_item_id", nullable = false)
    private UUID purchaseOrderItemId;

    @Column(name = "product_variant_id", nullable = false)
    private UUID productVariantId;

    @Column(
            name = "accepted_quantity",
            nullable = false,
            precision = MoneyConstants.DATABASE_PRECISION,
            scale = MoneyConstants.DATABASE_SCALE
    )
    private BigDecimal acceptedQuantity;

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
            name = "rejected_quantity",
            nullable = false,
            precision = MoneyConstants.DATABASE_PRECISION,
            scale = MoneyConstants.DATABASE_SCALE
    )
    private BigDecimal rejectedQuantity;

    @Column(
            name = "short_delivered_quantity",
            nullable = false,
            precision = MoneyConstants.DATABASE_PRECISION,
            scale = MoneyConstants.DATABASE_SCALE
    )
    private BigDecimal shortDeliveredQuantity;

    @Column(
            name = "unit_cost",
            nullable = false,
            precision = MoneyConstants.DATABASE_PRECISION,
            scale = MoneyConstants.DATABASE_SCALE
    )
    private BigDecimal unitCost;

    @Column(name = "currency", nullable = false, length = 3)
    private String currency;

    @Column(name = "batch_number", length = 100)
    private String batchNumber;

    @Column(name = "manufacture_date")
    private LocalDate manufactureDate;

    @Column(name = "expiry_date")
    private LocalDate expiryDate;

    @Column(name = "accepted_serials_json", columnDefinition = "TEXT")
    private String acceptedSerialsJson;

    @Column(name = "damaged_serials_json", columnDefinition = "TEXT")
    private String damagedSerialsJson;

    @Column(name = "quarantined_serials_json", columnDefinition = "TEXT")
    private String quarantinedSerialsJson;

    @Enumerated(EnumType.STRING)
    @Column(name = "inspection_outcome", nullable = false, length = 30)
    private InspectionOutcome inspectionOutcome;

    @Column(name = "discrepancy_reason", columnDefinition = "TEXT")
    private String discrepancyReason;

    @Column(name = "inventory_movement_id")
    private UUID inventoryMovementId;

    protected GoodsReceiptItemEntity() {
    }

    public GoodsReceiptItemEntity(
            UUID companyId,
            UUID goodsReceiptId,
            UUID purchaseOrderItemId,
            UUID productVariantId,
            BigDecimal acceptedQuantity,
            BigDecimal damagedQuantity,
            BigDecimal quarantinedQuantity,
            BigDecimal rejectedQuantity,
            BigDecimal shortDeliveredQuantity,
            BigDecimal unitCost,
            String currency,
            String batchNumber,
            LocalDate manufactureDate,
            LocalDate expiryDate,
            String acceptedSerialsJson,
            String damagedSerialsJson,
            String quarantinedSerialsJson,
            String discrepancyReason,
            UUID inventoryMovementId
    ) {
        assignCompanyId(companyId);
        this.goodsReceiptId = Objects.requireNonNull(goodsReceiptId, "goodsReceiptId is required");
        this.purchaseOrderItemId = Objects.requireNonNull(purchaseOrderItemId, "purchaseOrderItemId is required");
        this.productVariantId = Objects.requireNonNull(productVariantId, "productVariantId is required");
        this.acceptedQuantity = nonNegative(acceptedQuantity);
        this.damagedQuantity = nonNegative(damagedQuantity);
        this.quarantinedQuantity = nonNegative(quarantinedQuantity);
        this.rejectedQuantity = nonNegative(rejectedQuantity);
        this.shortDeliveredQuantity = nonNegative(shortDeliveredQuantity);

        BigDecimal sum = MoneyConstants.normalizeStorageAmount(
                this.acceptedQuantity.add(this.damagedQuantity).add(this.quarantinedQuantity)
                        .add(this.rejectedQuantity).add(this.shortDeliveredQuantity)
        );
        if (sum.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessRuleException(
                    "INVALID_RECEIPT_LINE",
                    "Goods receipt line must specify at least one positive inspection quantity"
            );
        }

        this.unitCost = MoneyConstants.normalizeStorageAmount(Objects.requireNonNull(unitCost, "unitCost is required"));
        this.currency = currency != null ? currency : MoneyConstants.DEFAULT_CURRENCY_CODE;
        this.batchNumber = batchNumber;
        this.manufactureDate = manufactureDate;
        this.expiryDate = expiryDate;
        this.acceptedSerialsJson = acceptedSerialsJson;
        this.damagedSerialsJson = damagedSerialsJson;
        this.quarantinedSerialsJson = quarantinedSerialsJson;
        this.inspectionOutcome = resolveOutcome(
                this.acceptedQuantity,
                this.damagedQuantity,
                this.quarantinedQuantity,
                this.rejectedQuantity,
                this.shortDeliveredQuantity
        );
        this.discrepancyReason = discrepancyReason;
        this.inventoryMovementId = inventoryMovementId;
    }

    public BigDecimal stockEnteringQuantity() {
        return MoneyConstants.normalizeStorageAmount(
                acceptedQuantity.add(damagedQuantity).add(quarantinedQuantity)
        );
    }

    private static InspectionOutcome resolveOutcome(
            BigDecimal accepted,
            BigDecimal damaged,
            BigDecimal quarantined,
            BigDecimal rejected,
            BigDecimal shortDelivered
    ) {
        int positiveBuckets = 0;
        InspectionOutcome single = null;
        if (accepted.compareTo(BigDecimal.ZERO) > 0) {
            positiveBuckets++;
            single = InspectionOutcome.ACCEPTED;
        }
        if (damaged.compareTo(BigDecimal.ZERO) > 0) {
            positiveBuckets++;
            single = InspectionOutcome.DAMAGED;
        }
        if (quarantined.compareTo(BigDecimal.ZERO) > 0) {
            positiveBuckets++;
            single = InspectionOutcome.QUARANTINED;
        }
        if (rejected.compareTo(BigDecimal.ZERO) > 0) {
            positiveBuckets++;
            single = InspectionOutcome.REJECTED;
        }
        if (shortDelivered.compareTo(BigDecimal.ZERO) > 0) {
            positiveBuckets++;
            single = InspectionOutcome.SHORT_DELIVERED;
        }
        return positiveBuckets == 1 && single != null ? single : InspectionOutcome.MIXED;
    }

    private BigDecimal nonNegative(BigDecimal raw) {
        BigDecimal norm = MoneyConstants.normalizeStorageAmount(raw != null ? raw : BigDecimal.ZERO);
        if (norm.compareTo(BigDecimal.ZERO) < 0) {
            throw new BusinessRuleException("INVALID_QUANTITY", "Inspection quantities must not be negative");
        }
        return norm;
    }

    public UUID getGoodsReceiptId() {
        return goodsReceiptId;
    }

    public UUID getPurchaseOrderItemId() {
        return purchaseOrderItemId;
    }

    public UUID getProductVariantId() {
        return productVariantId;
    }

    public BigDecimal getAcceptedQuantity() {
        return acceptedQuantity;
    }

    public BigDecimal getDamagedQuantity() {
        return damagedQuantity;
    }

    public BigDecimal getQuarantinedQuantity() {
        return quarantinedQuantity;
    }

    public BigDecimal getRejectedQuantity() {
        return rejectedQuantity;
    }

    public BigDecimal getShortDeliveredQuantity() {
        return shortDeliveredQuantity;
    }

    public BigDecimal getUnitCost() {
        return unitCost;
    }

    public String getCurrency() {
        return currency;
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

    public String getAcceptedSerialsJson() {
        return acceptedSerialsJson;
    }

    public String getDamagedSerialsJson() {
        return damagedSerialsJson;
    }

    public String getQuarantinedSerialsJson() {
        return quarantinedSerialsJson;
    }

    public InspectionOutcome getInspectionOutcome() {
        return inspectionOutcome;
    }

    public String getDiscrepancyReason() {
        return discrepancyReason;
    }

    public UUID getInventoryMovementId() {
        return inventoryMovementId;
    }
}

