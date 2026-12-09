package com.company.inventory.inventory.domain;

import com.company.inventory.common.domain.MoneyConstants;
import com.company.inventory.common.domain.TenantScopedEntity;
import com.company.inventory.common.exception.BusinessRuleException;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "stock_transfer_items")
public class StockTransferItemEntity extends TenantScopedEntity {

    @Column(name = "transfer_id", nullable = false)
    private UUID transferId;

    @Column(name = "product_variant_id", nullable = false)
    private UUID productVariantId;

    @Column(name = "source_batch_id")
    private UUID sourceBatchId;

    @Column(name = "batch_number", length = 100)
    private String batchNumber;

    @Column(name = "manufacture_date")
    private LocalDate manufactureDate;

    @Column(name = "expiry_date")
    private LocalDate expiryDate;

    @Column(
            name = "requested_quantity",
            nullable = false,
            precision = MoneyConstants.DATABASE_PRECISION,
            scale = MoneyConstants.DATABASE_SCALE
    )
    private BigDecimal requestedQuantity;

    @Column(
            name = "dispatched_quantity",
            nullable = false,
            precision = MoneyConstants.DATABASE_PRECISION,
            scale = MoneyConstants.DATABASE_SCALE
    )
    private BigDecimal dispatchedQuantity;

    @Column(
            name = "received_quantity",
            nullable = false,
            precision = MoneyConstants.DATABASE_PRECISION,
            scale = MoneyConstants.DATABASE_SCALE
    )
    private BigDecimal receivedQuantity;

    @Column(
            name = "damaged_quantity",
            nullable = false,
            precision = MoneyConstants.DATABASE_PRECISION,
            scale = MoneyConstants.DATABASE_SCALE
    )
    private BigDecimal damagedQuantity;

    @Column(
            name = "lost_quantity",
            nullable = false,
            precision = MoneyConstants.DATABASE_PRECISION,
            scale = MoneyConstants.DATABASE_SCALE
    )
    private BigDecimal lostQuantity;

    @Column(name = "discrepancy_notes", columnDefinition = "TEXT")
    private String discrepancyNotes;

    @Column(name = "serial_numbers_json", columnDefinition = "TEXT")
    private String serialNumbersJson;

    protected StockTransferItemEntity() {
    }

    public StockTransferItemEntity(
            UUID companyId,
            UUID transferId,
            UUID productVariantId,
            UUID sourceBatchId,
            String batchNumber,
            LocalDate manufactureDate,
            LocalDate expiryDate,
            BigDecimal requestedQuantity,
            String serialNumbersJson
    ) {
        assignCompanyId(companyId);
        this.transferId = Objects.requireNonNull(transferId, "transferId is required");
        this.productVariantId = Objects.requireNonNull(productVariantId, "productVariantId is required");
        this.sourceBatchId = sourceBatchId;
        this.batchNumber = batchNumber;
        this.manufactureDate = manufactureDate;
        this.expiryDate = expiryDate;
        this.requestedQuantity = MoneyConstants.normalizeStorageAmount(
                Objects.requireNonNull(requestedQuantity, "requestedQuantity is required"));
        if (this.requestedQuantity.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessRuleException("INVALID_TRANSFER_QUANTITY", "Requested transfer quantity must be positive");
        }
        BigDecimal zero = MoneyConstants.normalizeStorageAmount(BigDecimal.ZERO);
        this.dispatchedQuantity = zero;
        this.receivedQuantity = zero;
        this.damagedQuantity = zero;
        this.lostQuantity = zero;
        this.serialNumbersJson = serialNumbersJson;
    }

    public void markDispatched(
            UUID sourceBatchId,
            String batchNumber,
            LocalDate manufactureDate,
            LocalDate expiryDate,
            BigDecimal dispatchedQty,
            String serialNumbersJson
    ) {
        this.sourceBatchId = sourceBatchId;
        this.batchNumber = batchNumber;
        this.manufactureDate = manufactureDate;
        this.expiryDate = expiryDate;
        this.dispatchedQuantity = MoneyConstants.normalizeStorageAmount(dispatchedQty);
        this.serialNumbersJson = serialNumbersJson;
    }

    public BigDecimal remainingInTransitQuantity() {
        return MoneyConstants.normalizeStorageAmount(
                dispatchedQuantity.subtract(receivedQuantity).subtract(damagedQuantity).subtract(lostQuantity).max(BigDecimal.ZERO)
        );
    }

    public void applyReceipt(BigDecimal goodQty, BigDecimal damagedQty, BigDecimal lostQty, String notes) {
        BigDecimal good = norm(goodQty);
        BigDecimal dmg = norm(damagedQty);
        BigDecimal lost = norm(lostQty);
        BigDecimal total = norm(good.add(dmg).add(lost));
        BigDecimal rem = remainingInTransitQuantity();
        if (total.compareTo(rem) > 0) {
            throw new BusinessRuleException(
                    "TRANSFER_RECEIPT_EXCEEDS_IN_TRANSIT",
                    "Receipt total " + total + " exceeds remaining in-transit quantity " + rem
            );
        }
        this.receivedQuantity = norm(this.receivedQuantity.add(good));
        this.damagedQuantity = norm(this.damagedQuantity.add(dmg));
        this.lostQuantity = norm(this.lostQuantity.add(lost));
        if (notes != null && !notes.isBlank()) {
            this.discrepancyNotes = this.discrepancyNotes == null || this.discrepancyNotes.isBlank()
                    ? notes.trim()
                    : this.discrepancyNotes + "; " + notes.trim();
        }
    }

    public boolean hasDiscrepancy() {
        return damagedQuantity.compareTo(BigDecimal.ZERO) > 0 || lostQuantity.compareTo(BigDecimal.ZERO) > 0;
    }

    private BigDecimal norm(BigDecimal val) {
        return MoneyConstants.normalizeStorageAmount(val != null ? val : BigDecimal.ZERO);
    }

    public UUID getTransferId() {
        return transferId;
    }

    public UUID getProductVariantId() {
        return productVariantId;
    }

    public UUID getSourceBatchId() {
        return sourceBatchId;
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

    public BigDecimal getRequestedQuantity() {
        return requestedQuantity;
    }

    public BigDecimal getDispatchedQuantity() {
        return dispatchedQuantity;
    }

    public BigDecimal getReceivedQuantity() {
        return receivedQuantity;
    }

    public BigDecimal getDamagedQuantity() {
        return damagedQuantity;
    }

    public BigDecimal getLostQuantity() {
        return lostQuantity;
    }

    public String getDiscrepancyNotes() {
        return discrepancyNotes;
    }

    public String getSerialNumbersJson() {
        return serialNumbersJson;
    }
}
