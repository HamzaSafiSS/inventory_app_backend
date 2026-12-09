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
@Table(name = "stock_counts")
public class StockCountEntity extends TenantScopedEntity {

    @Column(name = "warehouse_id", nullable = false)
    private UUID warehouseId;

    @Column(name = "count_number", nullable = false, length = 80)
    private String countNumber;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private StockCountStatus status;

    @Column(name = "notes", columnDefinition = "TEXT")
    private String notes;

    @Column(name = "started_by_user_id")
    private UUID startedByUserId;

    @Column(name = "completed_by_user_id")
    private UUID completedByUserId;

    @Column(name = "completed_at")
    private Instant completedAt;

    protected StockCountEntity() {
    }

    public StockCountEntity(
            UUID companyId,
            UUID warehouseId,
            String countNumber,
            String notes,
            UUID startedByUserId
    ) {
        assignCompanyId(companyId);
        this.warehouseId = Objects.requireNonNull(warehouseId, "warehouseId is required");
        this.countNumber = Objects.requireNonNull(countNumber, "countNumber is required").trim();
        this.status = StockCountStatus.OPEN;
        this.notes = notes;
        this.startedByUserId = startedByUserId;
    }

    public void complete(UUID completedByUserId, Instant completedAt) {
        if (this.status != StockCountStatus.OPEN) {
            throw new BusinessRuleException("STOCK_COUNT_NOT_OPEN", "Only OPEN stock counts can be completed");
        }
        this.status = StockCountStatus.COMPLETED;
        this.completedByUserId = completedByUserId;
        this.completedAt = completedAt != null ? completedAt : Instant.now();
    }

    public UUID getWarehouseId() {
        return warehouseId;
    }

    public String getCountNumber() {
        return countNumber;
    }

    public StockCountStatus getStatus() {
        return status;
    }

    public String getNotes() {
        return notes;
    }

    public UUID getStartedByUserId() {
        return startedByUserId;
    }

    public UUID getCompletedByUserId() {
        return completedByUserId;
    }

    public Instant getCompletedAt() {
        return completedAt;
    }
}

