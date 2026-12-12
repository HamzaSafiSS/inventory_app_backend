package com.company.inventory.returns.domain;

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
@Table(name = "return_items")
public class ReturnItemEntity extends TenantScopedEntity {

    @Column(name = "return_request_id", nullable = false, updatable = false)
    private UUID returnRequestId;

    @Column(name = "sales_order_item_id", nullable = false, updatable = false)
    private UUID salesOrderItemId;

    @Column(name = "product_variant_id", nullable = false, updatable = false)
    private UUID productVariantId;

    @Column(name = "receiving_warehouse_id", nullable = false, updatable = false)
    private UUID receivingWarehouseId;

    @Column(name = "sku_snapshot", nullable = false, length = 100, updatable = false)
    private String skuSnapshot;

    @Column(name = "product_name_snapshot", nullable = false, length = 255, updatable = false)
    private String productNameSnapshot;

    @Column(name = "variant_name_snapshot", nullable = false, length = 255, updatable = false)
    private String variantNameSnapshot;

    @Column(name = "requested_quantity", nullable = false, precision = MoneyConstants.DATABASE_PRECISION, scale = MoneyConstants.DATABASE_SCALE, updatable = false)
    private BigDecimal requestedQuantity;

    @Column(name = "approved_quantity", nullable = false, precision = MoneyConstants.DATABASE_PRECISION, scale = MoneyConstants.DATABASE_SCALE)
    private BigDecimal approvedQuantity;

    @Column(name = "received_quantity", nullable = false, precision = MoneyConstants.DATABASE_PRECISION, scale = MoneyConstants.DATABASE_SCALE)
    private BigDecimal receivedQuantity;

    @Column(name = "restocked_quantity", nullable = false, precision = MoneyConstants.DATABASE_PRECISION, scale = MoneyConstants.DATABASE_SCALE)
    private BigDecimal restockedQuantity;

    @Column(name = "damaged_quantity", nullable = false, precision = MoneyConstants.DATABASE_PRECISION, scale = MoneyConstants.DATABASE_SCALE)
    private BigDecimal damagedQuantity;

    @Column(name = "quarantined_quantity", nullable = false, precision = MoneyConstants.DATABASE_PRECISION, scale = MoneyConstants.DATABASE_SCALE)
    private BigDecimal quarantinedQuantity;

    @Column(name = "rejected_quantity", nullable = false, precision = MoneyConstants.DATABASE_PRECISION, scale = MoneyConstants.DATABASE_SCALE)
    private BigDecimal rejectedQuantity;

    @Enumerated(EnumType.STRING)
    @Column(name = "return_condition", length = 30)
    private ReturnCondition returnCondition;

    @Column(name = "original_unit_cost", precision = MoneyConstants.DATABASE_PRECISION, scale = MoneyConstants.DATABASE_SCALE)
    private BigDecimal originalUnitCost;

    @Column(name = "original_cost_layer_id")
    private UUID originalCostLayerId;

    @Column(name = "currency", nullable = false, length = 3, updatable = false)
    private String currency;

    @Column(name = "notes", columnDefinition = "TEXT")
    private String notes;

    protected ReturnItemEntity() {
    }

    public ReturnItemEntity(
            UUID companyId,
            UUID returnRequestId,
            UUID salesOrderItemId,
            UUID productVariantId,
            UUID receivingWarehouseId,
            String skuSnapshot,
            String productNameSnapshot,
            String variantNameSnapshot,
            BigDecimal requestedQuantity,
            ReturnCondition returnCondition,
            String currency,
            String notes
    ) {
        assignCompanyId(companyId);
        this.returnRequestId = Objects.requireNonNull(returnRequestId, "returnRequestId is required");
        this.salesOrderItemId = Objects.requireNonNull(salesOrderItemId, "salesOrderItemId is required");
        this.productVariantId = Objects.requireNonNull(productVariantId, "productVariantId is required");
        this.receivingWarehouseId = Objects.requireNonNull(receivingWarehouseId, "receivingWarehouseId is required");
        this.skuSnapshot = Objects.requireNonNull(skuSnapshot, "skuSnapshot is required");
        this.productNameSnapshot = Objects.requireNonNull(productNameSnapshot, "productNameSnapshot is required");
        this.variantNameSnapshot = Objects.requireNonNull(variantNameSnapshot, "variantNameSnapshot is required");
        BigDecimal qty = MoneyConstants.normalizeStorageAmount(requestedQuantity);
        if (qty == null || qty.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessRuleException("INVALID_QUANTITY", "Requested return quantity must be greater than zero");
        }
        this.requestedQuantity = qty;
        this.approvedQuantity = MoneyConstants.normalizeStorageAmount(BigDecimal.ZERO);
        this.receivedQuantity = MoneyConstants.normalizeStorageAmount(BigDecimal.ZERO);
        this.restockedQuantity = MoneyConstants.normalizeStorageAmount(BigDecimal.ZERO);
        this.damagedQuantity = MoneyConstants.normalizeStorageAmount(BigDecimal.ZERO);
        this.quarantinedQuantity = MoneyConstants.normalizeStorageAmount(BigDecimal.ZERO);
        this.rejectedQuantity = MoneyConstants.normalizeStorageAmount(BigDecimal.ZERO);
        this.returnCondition = returnCondition;
        this.currency = currency != null ? currency : "ETB";
        this.notes = notes;
    }

    public void approve() {
        this.approvedQuantity = this.requestedQuantity;
    }

    public void recordInspection(
            BigDecimal received,
            BigDecimal restocked,
            BigDecimal damaged,
            BigDecimal quarantined,
            BigDecimal rejected,
            BigDecimal originalUnitCost,
            UUID originalCostLayerId
    ) {
        BigDecimal receivedQty = nonNegative(received, "receivedQuantity");
        BigDecimal restockQty = nonNegative(restocked, "restockedQuantity");
        BigDecimal damagedQty = nonNegative(damaged, "damagedQuantity");
        BigDecimal quarantinedQty = nonNegative(quarantined, "quarantinedQuantity");
        BigDecimal rejectedQty = nonNegative(rejected, "rejectedQuantity");

        if (receivedQty.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessRuleException("INVALID_QUANTITY", "Received quantity must be greater than zero");
        }
        if (receivedQty.compareTo(this.approvedQuantity) > 0) {
            throw new BusinessRuleException(
                    "RETURN_RECEIVED_EXCEEDS_APPROVED",
                    "Received quantity (" + receivedQty + ") exceeds approved quantity (" + this.approvedQuantity + ")"
            );
        }
        BigDecimal dispositionTotal = restockQty.add(damagedQty).add(quarantinedQty).add(rejectedQty);
        if (dispositionTotal.compareTo(receivedQty) != 0) {
            throw new BusinessRuleException(
                    "RETURN_DISPOSITION_MISMATCH",
                    "Restocked, damaged, quarantined, and rejected quantities must equal the received quantity"
            );
        }
        if (restockQty.compareTo(BigDecimal.ZERO) > 0 && originalUnitCost == null) {
            throw new BusinessRuleException(
                    "ORIGINAL_COST_REQUIRED",
                    "An original consumed unit cost is required to restock returned goods"
            );
        }
        this.receivedQuantity = receivedQty;
        this.restockedQuantity = restockQty;
        this.damagedQuantity = damagedQty;
        this.quarantinedQuantity = quarantinedQty;
        this.rejectedQuantity = rejectedQty;
        if (originalUnitCost != null) {
            this.originalUnitCost = MoneyConstants.normalizeStorageAmount(originalUnitCost);
        }
        this.originalCostLayerId = originalCostLayerId;
    }

    public boolean isInspected() {
        return this.receivedQuantity.compareTo(BigDecimal.ZERO) > 0;
    }

    private static BigDecimal nonNegative(BigDecimal raw, String fieldName) {
        BigDecimal value = MoneyConstants.normalizeStorageAmount(raw != null ? raw : BigDecimal.ZERO);
        if (value.compareTo(BigDecimal.ZERO) < 0) {
            throw new BusinessRuleException("INVALID_QUANTITY", fieldName + " must not be negative");
        }
        return value;
    }

    public UUID getReturnRequestId() {
        return returnRequestId;
    }

    public UUID getSalesOrderItemId() {
        return salesOrderItemId;
    }

    public UUID getProductVariantId() {
        return productVariantId;
    }

    public UUID getReceivingWarehouseId() {
        return receivingWarehouseId;
    }

    public String getSkuSnapshot() {
        return skuSnapshot;
    }

    public String getProductNameSnapshot() {
        return productNameSnapshot;
    }

    public String getVariantNameSnapshot() {
        return variantNameSnapshot;
    }

    public BigDecimal getRequestedQuantity() {
        return requestedQuantity;
    }

    public BigDecimal getApprovedQuantity() {
        return approvedQuantity;
    }

    public BigDecimal getReceivedQuantity() {
        return receivedQuantity;
    }

    public BigDecimal getRestockedQuantity() {
        return restockedQuantity;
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

    public ReturnCondition getReturnCondition() {
        return returnCondition;
    }

    public BigDecimal getOriginalUnitCost() {
        return originalUnitCost;
    }

    public UUID getOriginalCostLayerId() {
        return originalCostLayerId;
    }

    public String getCurrency() {
        return currency;
    }

    public String getNotes() {
        return notes;
    }
}
