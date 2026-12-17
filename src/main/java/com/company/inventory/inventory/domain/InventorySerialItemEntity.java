package com.company.inventory.inventory.domain;

import com.company.inventory.common.domain.TenantScopedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "inventory_serial_items")
public class InventorySerialItemEntity extends TenantScopedEntity {

    @Column(name = "warehouse_id")
    private UUID warehouseId;

    @Column(name = "product_variant_id", nullable = false)
    private UUID productVariantId;

    @Column(name = "batch_id")
    private UUID batchId;

    @Column(name = "serial_number", nullable = false, length = 150)
    private String serialNumber;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private SerialItemStatus status;

    @Column(name = "reservation_id")
    private UUID reservationId;

    @Column(name = "transfer_id")
    private UUID transferId;

    @Column(name = "cost_layer_id")
    private UUID costLayerId;

    protected InventorySerialItemEntity() {
    }

    public InventorySerialItemEntity(
            UUID companyId,
            UUID warehouseId,
            UUID productVariantId,
            UUID batchId,
            String serialNumber,
            UUID costLayerId
    ) {
        assignCompanyId(companyId);
        this.warehouseId = warehouseId;
        this.productVariantId = Objects.requireNonNull(productVariantId, "productVariantId is required");
        this.batchId = batchId;
        this.serialNumber = Objects.requireNonNull(serialNumber, "serialNumber is required").trim();
        this.status = SerialItemStatus.AVAILABLE;
        this.costLayerId = costLayerId;
    }

    public void markReserved(UUID reservationId) {
        this.status = SerialItemStatus.RESERVED;
        this.reservationId = reservationId;
    }

    public void releaseReservation() {
        this.status = SerialItemStatus.AVAILABLE;
        this.reservationId = null;
    }

    public void markDispatched() {
        this.status = SerialItemStatus.DISPATCHED;
        this.reservationId = null;
    }

    public void markAdjustedOut() {
        this.status = SerialItemStatus.ADJUSTED_OUT;
        this.reservationId = null;
    }

    public void markDamaged() {
        this.status = SerialItemStatus.DAMAGED;
        this.reservationId = null;
    }

    public void markQuarantined() {
        this.status = SerialItemStatus.QUARANTINED;
        this.reservationId = null;
    }

    public void restoreAvailable() {
        this.status = SerialItemStatus.AVAILABLE;
    }

    public void markInTransit(UUID transferId) {
        this.status = SerialItemStatus.IN_TRANSIT;
        this.transferId = transferId;
        this.reservationId = null;
    }

    public void receiveAtDestination(
            UUID destinationWarehouseId,
            UUID destinationBatchId,
            UUID newCostLayerId,
            SerialItemStatus targetStatus
    ) {
        this.warehouseId = destinationWarehouseId;
        this.batchId = destinationBatchId;
        this.costLayerId = newCostLayerId;
        this.transferId = null;
        this.status = targetStatus;
    }

    /**
     * Re-admits a previously dispatched serial item into the receiving warehouse on return inspection.
     */
    public void returnToWarehouse(
            UUID receivingWarehouseId,
            UUID returnedBatchId,
            UUID newCostLayerId,
            SerialItemStatus targetStatus
    ) {
        this.warehouseId = receivingWarehouseId;
        this.batchId = returnedBatchId;
        this.costLayerId = newCostLayerId;
        this.reservationId = null;
        this.transferId = null;
        this.status = targetStatus;
    }

    public void markLostInTransfer() {
        this.status = SerialItemStatus.ADJUSTED_OUT;
        this.transferId = null;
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

    public String getSerialNumber() {
        return serialNumber;
    }

    public SerialItemStatus getStatus() {
        return status;
    }

    public UUID getReservationId() {
        return reservationId;
    }

    public UUID getTransferId() {
        return transferId;
    }

    public UUID getCostLayerId() {
        return costLayerId;
    }
}

