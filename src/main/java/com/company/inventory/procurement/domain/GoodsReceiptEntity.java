package com.company.inventory.procurement.domain;

import com.company.inventory.common.domain.TenantScopedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "goods_receipts")
public class GoodsReceiptEntity extends TenantScopedEntity {

    @Column(name = "receipt_number", nullable = false, length = 80)
    private String receiptNumber;

    @Column(name = "purchase_order_id", nullable = false)
    private UUID purchaseOrderId;

    @Column(name = "supplier_id", nullable = false)
    private UUID supplierId;

    @Column(name = "warehouse_id", nullable = false)
    private UUID warehouseId;

    @Column(name = "supplier_delivery_note", length = 120)
    private String supplierDeliveryNote;

    @Column(name = "received_by_user_id")
    private UUID receivedByUserId;

    @Column(name = "inspected_by_user_id")
    private UUID inspectedByUserId;

    @Column(name = "received_at", nullable = false)
    private Instant receivedAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "inspection_status", nullable = false, length = 30)
    private GoodsReceiptInspectionStatus inspectionStatus;

    @Column(name = "notes", columnDefinition = "TEXT")
    private String notes;

    protected GoodsReceiptEntity() {
    }

    public GoodsReceiptEntity(
            UUID companyId,
            String receiptNumber,
            UUID purchaseOrderId,
            UUID supplierId,
            UUID warehouseId,
            String supplierDeliveryNote,
            UUID receivedByUserId,
            UUID inspectedByUserId,
            Instant receivedAt,
            GoodsReceiptInspectionStatus inspectionStatus,
            String notes
    ) {
        assignCompanyId(companyId);
        this.receiptNumber = Objects.requireNonNull(receiptNumber, "receiptNumber is required").trim();
        this.purchaseOrderId = Objects.requireNonNull(purchaseOrderId, "purchaseOrderId is required");
        this.supplierId = Objects.requireNonNull(supplierId, "supplierId is required");
        this.warehouseId = Objects.requireNonNull(warehouseId, "warehouseId is required");
        this.supplierDeliveryNote = supplierDeliveryNote;
        this.receivedByUserId = receivedByUserId;
        this.inspectedByUserId = inspectedByUserId != null ? inspectedByUserId : receivedByUserId;
        this.receivedAt = receivedAt != null ? receivedAt : Instant.now();
        this.inspectionStatus = Objects.requireNonNull(inspectionStatus, "inspectionStatus is required");
        this.notes = notes;
    }

    public String getReceiptNumber() {
        return receiptNumber;
    }

    public UUID getPurchaseOrderId() {
        return purchaseOrderId;
    }

    public UUID getSupplierId() {
        return supplierId;
    }

    public UUID getWarehouseId() {
        return warehouseId;
    }

    public String getSupplierDeliveryNote() {
        return supplierDeliveryNote;
    }

    public UUID getReceivedByUserId() {
        return receivedByUserId;
    }

    public UUID getInspectedByUserId() {
        return inspectedByUserId;
    }

    public Instant getReceivedAt() {
        return receivedAt;
    }

    public GoodsReceiptInspectionStatus getInspectionStatus() {
        return inspectionStatus;
    }

    public String getNotes() {
        return notes;
    }
}

