package com.company.inventory.fulfillment.domain;

import com.company.inventory.common.domain.MoneyConstants;
import com.company.inventory.common.domain.TenantScopedEntity;
import com.company.inventory.common.exception.BusinessRuleException;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "picking_task_items")
public class PickingTaskItemEntity extends TenantScopedEntity {

    @Column(name = "picking_task_id", nullable = false)
    private UUID pickingTaskId;

    @Column(name = "fulfillment_id", nullable = false)
    private UUID fulfillmentId;

    @Column(name = "order_item_id", nullable = false)
    private UUID orderItemId;

    @Column(name = "product_variant_id", nullable = false)
    private UUID productVariantId;

    @Column(name = "sku_snapshot", nullable = false, length = 100)
    private String skuSnapshot;

    @Column(name = "bin_location", length = 100)
    private String binLocation;

    @Column(name = "requested_quantity", nullable = false, precision = MoneyConstants.DATABASE_PRECISION, scale = MoneyConstants.DATABASE_SCALE)
    private BigDecimal requestedQuantity;

    @Column(name = "picked_quantity", nullable = false, precision = MoneyConstants.DATABASE_PRECISION, scale = MoneyConstants.DATABASE_SCALE)
    private BigDecimal pickedQuantity;

    @Column(name = "packed_quantity", nullable = false, precision = MoneyConstants.DATABASE_PRECISION, scale = MoneyConstants.DATABASE_SCALE)
    private BigDecimal packedQuantity;

    @Column(name = "shortage_quantity", nullable = false, precision = MoneyConstants.DATABASE_PRECISION, scale = MoneyConstants.DATABASE_SCALE)
    private BigDecimal shortageQuantity;

    @Column(name = "dispatched_quantity", nullable = false, precision = MoneyConstants.DATABASE_PRECISION, scale = MoneyConstants.DATABASE_SCALE)
    private BigDecimal dispatchedQuantity;

    @Enumerated(EnumType.STRING)
    @Column(name = "picking_status", nullable = false, length = 30)
    private PickingItemStatus pickingStatus;

    @Column(name = "picked_batch_id")
    private UUID pickedBatchId;

    @Column(name = "picked_batch_number", length = 100)
    private String pickedBatchNumber;

    @Column(name = "picked_serials_json", columnDefinition = "TEXT")
    private String pickedSerialsJson;

    @Column(name = "discrepancy_reason", columnDefinition = "TEXT")
    private String discrepancyReason;

    @Column(name = "inventory_movement_id")
    private UUID inventoryMovementId;

    protected PickingTaskItemEntity() {
    }

    public PickingTaskItemEntity(
            UUID companyId,
            UUID pickingTaskId,
            UUID fulfillmentId,
            UUID orderItemId,
            UUID productVariantId,
            String skuSnapshot,
            String binLocation,
            BigDecimal requestedQuantity
    ) {
        assignCompanyId(companyId);
        this.pickingTaskId = Objects.requireNonNull(pickingTaskId, "pickingTaskId is required");
        this.fulfillmentId = Objects.requireNonNull(fulfillmentId, "fulfillmentId is required");
        this.orderItemId = Objects.requireNonNull(orderItemId, "orderItemId is required");
        this.productVariantId = Objects.requireNonNull(productVariantId, "productVariantId is required");
        if (skuSnapshot == null || skuSnapshot.isBlank()) {
            throw new IllegalArgumentException("skuSnapshot is required");
        }
        if (requestedQuantity == null || requestedQuantity.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessRuleException("INVALID_QUANTITY", "requestedQuantity must be positive");
        }
        this.skuSnapshot = skuSnapshot.trim();
        this.binLocation = binLocation;
        this.requestedQuantity = requestedQuantity;
        this.pickedQuantity = BigDecimal.ZERO;
        this.packedQuantity = BigDecimal.ZERO;
        this.shortageQuantity = BigDecimal.ZERO;
        this.dispatchedQuantity = BigDecimal.ZERO;
        this.pickingStatus = PickingItemStatus.PENDING;
    }

    public void recordPick(
            BigDecimal pickedQty,
            BigDecimal shortageQty,
            UUID pickedBatchId,
            String pickedBatchNumber,
            String pickedSerialsJson,
            String discrepancyReason,
            String binLocation
    ) {
        BigDecimal effectivePicked = pickedQty != null ? pickedQty : BigDecimal.ZERO;
        BigDecimal effectiveShortage = shortageQty != null ? shortageQty : BigDecimal.ZERO;
        if (effectivePicked.compareTo(BigDecimal.ZERO) < 0 || effectiveShortage.compareTo(BigDecimal.ZERO) < 0) {
            throw new BusinessRuleException("INVALID_QUANTITY", "Picked and shortage quantities must be non-negative");
        }
        if (effectivePicked.compareTo(this.requestedQuantity) > 0) {
            throw new BusinessRuleException(
                    "PICKED_QUANTITY_EXCEEDS_REQUESTED",
                    "Picked quantity (" + effectivePicked + ") cannot exceed allocated/requested quantity (" + this.requestedQuantity + ")"
            );
        }
        if (effectivePicked.add(effectiveShortage).compareTo(this.requestedQuantity) > 0) {
            throw new BusinessRuleException(
                    "PICKED_AND_SHORTAGE_EXCEED_REQUESTED",
                    "Picked + shortage quantity cannot exceed requested quantity (" + this.requestedQuantity + ")"
            );
        }
        if (effectiveShortage.compareTo(BigDecimal.ZERO) > 0
                && (discrepancyReason == null || discrepancyReason.isBlank())) {
            throw new BusinessRuleException(
                    "DISCREPANCY_REASON_REQUIRED",
                    "Discrepancy reason is required when recording a picking shortage"
            );
        }
        this.pickedQuantity = effectivePicked;
        this.shortageQuantity = effectiveShortage;
        this.pickedBatchId = pickedBatchId;
        this.pickedBatchNumber = pickedBatchNumber;
        this.pickedSerialsJson = pickedSerialsJson;
        this.discrepancyReason = discrepancyReason;
        if (binLocation != null && !binLocation.isBlank()) {
            this.binLocation = binLocation.trim();
        }
        if (effectiveShortage.compareTo(BigDecimal.ZERO) > 0) {
            this.pickingStatus = PickingItemStatus.SHORTAGE;
        } else if (effectivePicked.compareTo(BigDecimal.ZERO) == 0) {
            this.pickingStatus = PickingItemStatus.FAILED;
        } else {
            this.pickingStatus = PickingItemStatus.PICKED;
        }
    }

    public void recordPack(BigDecimal packedQty) {
        if (packedQty == null || packedQty.compareTo(BigDecimal.ZERO) < 0) {
            throw new BusinessRuleException("INVALID_QUANTITY", "Packed quantity must be non-negative");
        }
        if (packedQty.compareTo(this.pickedQuantity) > 0) {
            throw new BusinessRuleException(
                    "PACKED_QUANTITY_EXCEEDS_PICKED",
                    "Packed quantity (" + packedQty + ") cannot exceed picked quantity (" + this.pickedQuantity + ")"
            );
        }
        this.packedQuantity = packedQty;
    }

    public void recordDispatched(BigDecimal dispatchQty, UUID inventoryMovementId) {
        if (dispatchQty == null || dispatchQty.compareTo(BigDecimal.ZERO) < 0) {
            throw new BusinessRuleException("INVALID_QUANTITY", "Dispatched quantity must be non-negative");
        }
        if (dispatchQty.compareTo(this.packedQuantity) > 0) {
            throw new BusinessRuleException(
                    "DISPATCHED_QUANTITY_EXCEEDS_PACKED",
                    "Dispatched quantity (" + dispatchQty + ") cannot exceed packed quantity (" + this.packedQuantity + ")"
            );
        }
        this.dispatchedQuantity = dispatchQty;
        this.inventoryMovementId = inventoryMovementId;
    }

    public void markFailed() {
        if (this.pickingStatus == PickingItemStatus.PENDING) {
            this.pickingStatus = PickingItemStatus.FAILED;
        }
    }

    public void markCancelled() {
        if (this.pickingStatus == PickingItemStatus.PENDING) {
            this.pickingStatus = PickingItemStatus.CANCELLED;
        }
    }

    public UUID getPickingTaskId() {
        return pickingTaskId;
    }

    public UUID getFulfillmentId() {
        return fulfillmentId;
    }

    public UUID getOrderItemId() {
        return orderItemId;
    }

    public UUID getProductVariantId() {
        return productVariantId;
    }

    public String getSkuSnapshot() {
        return skuSnapshot;
    }

    public String getBinLocation() {
        return binLocation;
    }

    public BigDecimal getRequestedQuantity() {
        return requestedQuantity;
    }

    public BigDecimal getPickedQuantity() {
        return pickedQuantity;
    }

    public BigDecimal getPackedQuantity() {
        return packedQuantity;
    }

    public BigDecimal getShortageQuantity() {
        return shortageQuantity;
    }

    public BigDecimal getDispatchedQuantity() {
        return dispatchedQuantity;
    }

    public PickingItemStatus getPickingStatus() {
        return pickingStatus;
    }

    public UUID getPickedBatchId() {
        return pickedBatchId;
    }

    public String getPickedBatchNumber() {
        return pickedBatchNumber;
    }

    public String getPickedSerialsJson() {
        return pickedSerialsJson;
    }

    public String getDiscrepancyReason() {
        return discrepancyReason;
    }

    public UUID getInventoryMovementId() {
        return inventoryMovementId;
    }
}

