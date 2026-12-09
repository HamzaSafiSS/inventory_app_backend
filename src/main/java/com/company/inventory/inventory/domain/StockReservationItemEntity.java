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
@Table(name = "stock_reservation_items")
public class StockReservationItemEntity extends TenantScopedEntity {

    @Column(name = "reservation_id", nullable = false)
    private UUID reservationId;

    @Column(name = "warehouse_id", nullable = false)
    private UUID warehouseId;

    @Column(name = "product_variant_id", nullable = false)
    private UUID productVariantId;

    @Column(name = "batch_id")
    private UUID batchId;

    @Column(
            name = "requested_quantity",
            nullable = false,
            precision = MoneyConstants.DATABASE_PRECISION,
            scale = MoneyConstants.DATABASE_SCALE
    )
    private BigDecimal requestedQuantity;

    @Column(
            name = "reserved_quantity",
            nullable = false,
            precision = MoneyConstants.DATABASE_PRECISION,
            scale = MoneyConstants.DATABASE_SCALE
    )
    private BigDecimal reservedQuantity;

    @Column(
            name = "fulfilled_quantity",
            nullable = false,
            precision = MoneyConstants.DATABASE_PRECISION,
            scale = MoneyConstants.DATABASE_SCALE
    )
    private BigDecimal fulfilledQuantity;

    @Column(
            name = "released_quantity",
            nullable = false,
            precision = MoneyConstants.DATABASE_PRECISION,
            scale = MoneyConstants.DATABASE_SCALE
    )
    private BigDecimal releasedQuantity;

    @Column(name = "serial_numbers_json", columnDefinition = "TEXT")
    private String serialNumbersJson;

    protected StockReservationItemEntity() {
    }

    public StockReservationItemEntity(
            UUID companyId,
            UUID reservationId,
            UUID warehouseId,
            UUID productVariantId,
            UUID batchId,
            BigDecimal requestedQuantity,
            String serialNumbersJson
    ) {
        assignCompanyId(companyId);
        this.reservationId = Objects.requireNonNull(reservationId, "reservationId is required");
        this.warehouseId = Objects.requireNonNull(warehouseId, "warehouseId is required");
        this.productVariantId = Objects.requireNonNull(productVariantId, "productVariantId is required");
        this.batchId = batchId;
        this.requestedQuantity = MoneyConstants.normalizeStorageAmount(
                Objects.requireNonNull(requestedQuantity, "requestedQuantity is required"));
        this.reservedQuantity = this.requestedQuantity;
        BigDecimal zero = MoneyConstants.normalizeStorageAmount(BigDecimal.ZERO);
        this.fulfilledQuantity = zero;
        this.releasedQuantity = zero;
        this.serialNumbersJson = serialNumbersJson;
    }

    public BigDecimal remainingReservedQuantity() {
        return MoneyConstants.normalizeStorageAmount(
                reservedQuantity.subtract(fulfilledQuantity).subtract(releasedQuantity).max(BigDecimal.ZERO));
    }

    public void consumeForFulfillment(BigDecimal rawQty) {
        BigDecimal qty = MoneyConstants.normalizeStorageAmount(rawQty);
        BigDecimal rem = remainingReservedQuantity();
        if (qty.compareTo(rem) > 0) {
            throw new BusinessRuleException(
                    "RESERVATION_QUANTITY_EXCEEDED",
                    "Dispatch quantity exceeds remaining reserved quantity"
            );
        }
        this.fulfilledQuantity = MoneyConstants.normalizeStorageAmount(this.fulfilledQuantity.add(qty));
    }

    public BigDecimal releaseRemaining() {
        BigDecimal rem = remainingReservedQuantity();
        if (rem.compareTo(BigDecimal.ZERO) > 0) {
            this.releasedQuantity = MoneyConstants.normalizeStorageAmount(this.releasedQuantity.add(rem));
        }
        return rem;
    }

    public UUID getReservationId() {
        return reservationId;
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

    public BigDecimal getRequestedQuantity() {
        return requestedQuantity;
    }

    public BigDecimal getReservedQuantity() {
        return reservedQuantity;
    }

    public BigDecimal getFulfilledQuantity() {
        return fulfilledQuantity;
    }

    public BigDecimal getReleasedQuantity() {
        return releasedQuantity;
    }

    public String getSerialNumbersJson() {
        return serialNumbersJson;
    }
}

