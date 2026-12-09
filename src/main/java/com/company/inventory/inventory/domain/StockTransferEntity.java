package com.company.inventory.inventory.domain;

import com.company.inventory.common.domain.TenantScopedEntity;
import com.company.inventory.common.exception.BusinessRuleException;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "stock_transfers")
public class StockTransferEntity extends TenantScopedEntity {

    @Column(name = "transfer_number", nullable = false, length = 80)
    private String transferNumber;

    @Column(name = "source_warehouse_id", nullable = false)
    private UUID sourceWarehouseId;

    @Column(name = "destination_warehouse_id", nullable = false)
    private UUID destinationWarehouseId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private TransferStatus status;

    @Column(name = "notes", columnDefinition = "TEXT")
    private String notes;

    @Column(name = "created_by_user_id")
    private UUID createdByUserId;

    @Column(name = "dispatched_by_user_id")
    private UUID dispatchedByUserId;

    @Column(name = "dispatched_at")
    private Instant dispatchedAt;

    @Column(name = "received_by_user_id")
    private UUID receivedByUserId;

    @Column(name = "completed_at")
    private Instant completedAt;

    protected StockTransferEntity() {
    }

    public StockTransferEntity(
            UUID companyId,
            String transferNumber,
            UUID sourceWarehouseId,
            UUID destinationWarehouseId,
            String notes,
            UUID createdByUserId
    ) {
        assignCompanyId(companyId);
        this.transferNumber = Objects.requireNonNull(transferNumber, "transferNumber is required").trim();
        this.sourceWarehouseId = Objects.requireNonNull(sourceWarehouseId, "sourceWarehouseId is required");
        this.destinationWarehouseId = Objects.requireNonNull(destinationWarehouseId, "destinationWarehouseId is required");
        if (this.sourceWarehouseId.equals(this.destinationWarehouseId)) {
            throw new BusinessRuleException(
                    "SAME_SOURCE_AND_DESTINATION_WAREHOUSE",
                    "Source and destination warehouses must be different"
            );
        }
        this.status = TransferStatus.DRAFT;
        this.notes = notes;
        this.createdByUserId = createdByUserId;
    }

    public void markDispatched(UUID dispatchedByUserId, Instant now) {
        if (this.status != TransferStatus.DRAFT) {
            throw new BusinessRuleException("TRANSFER_NOT_DRAFT", "Only DRAFT transfers can be dispatched");
        }
        this.status = TransferStatus.IN_TRANSIT;
        this.dispatchedByUserId = dispatchedByUserId;
        this.dispatchedAt = now != null ? now : Instant.now();
    }

    public void updateReceiptProgress(boolean fullySettled, boolean hasDiscrepancy, UUID receivedByUserId, Instant now) {
        if (this.status != TransferStatus.IN_TRANSIT && this.status != TransferStatus.PARTIALLY_RECEIVED) {
            throw new BusinessRuleException(
                    "TRANSFER_NOT_RECEIVABLE",
                    "Only IN_TRANSIT or PARTIALLY_RECEIVED transfers can be received"
            );
        }
        this.receivedByUserId = receivedByUserId;
        if (fullySettled) {
            this.status = hasDiscrepancy ? TransferStatus.RECEIVED_WITH_DISCREPANCY : TransferStatus.RECEIVED;
            this.completedAt = now != null ? now : Instant.now();
        } else {
            this.status = TransferStatus.PARTIALLY_RECEIVED;
        }
    }

    public void cancel() {
        if (this.status != TransferStatus.DRAFT) {
            throw new BusinessRuleException("TRANSFER_NOT_CANCELLABLE", "Only DRAFT transfers can be cancelled");
        }
        this.status = TransferStatus.CANCELLED;
    }

    public String getTransferNumber() {
        return transferNumber;
    }

    public UUID getSourceWarehouseId() {
        return sourceWarehouseId;
    }

    public UUID getDestinationWarehouseId() {
        return destinationWarehouseId;
    }

    public TransferStatus getStatus() {
        return status;
    }

    public String getNotes() {
        return notes;
    }

    public UUID getCreatedByUserId() {
        return createdByUserId;
    }

    public UUID getDispatchedByUserId() {
        return dispatchedByUserId;
    }

    public Instant getDispatchedAt() {
        return dispatchedAt;
    }

    public UUID getReceivedByUserId() {
        return receivedByUserId;
    }

    public Instant getCompletedAt() {
        return completedAt;
    }
}

