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
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "dispatch_records")
public class DispatchRecordEntity extends TenantScopedEntity {

    @Column(name = "fulfillment_id", nullable = false)
    private UUID fulfillmentId;

    @Column(name = "dispatch_number", nullable = false, length = 80)
    private String dispatchNumber;

    @Enumerated(EnumType.STRING)
    @Column(name = "dispatch_status", nullable = false, length = 30)
    private DispatchStatus dispatchStatus;

    @Column(name = "dispatched_at", nullable = false)
    private Instant dispatchedAt;

    @Column(name = "dispatched_by_user_id")
    private UUID dispatchedByUserId;

    @Column(name = "total_dispatched_quantity", nullable = false, precision = MoneyConstants.DATABASE_PRECISION, scale = MoneyConstants.DATABASE_SCALE)
    private BigDecimal totalDispatchedQuantity;

    @Column(name = "carrier_reference", length = 120)
    private String carrierReference;

    @Column(name = "notes", columnDefinition = "TEXT")
    private String notes;

    protected DispatchRecordEntity() {
    }

    public DispatchRecordEntity(
            UUID companyId,
            UUID fulfillmentId,
            String dispatchNumber,
            Instant dispatchedAt,
            UUID dispatchedByUserId,
            BigDecimal totalDispatchedQuantity,
            String carrierReference,
            String notes
    ) {
        assignCompanyId(companyId);
        this.fulfillmentId = Objects.requireNonNull(fulfillmentId, "fulfillmentId is required");
        if (dispatchNumber == null || dispatchNumber.isBlank()) {
            throw new IllegalArgumentException("dispatchNumber is required");
        }
        if (totalDispatchedQuantity == null || totalDispatchedQuantity.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessRuleException("INVALID_DISPATCH_QUANTITY", "totalDispatchedQuantity must be positive");
        }
        this.dispatchNumber = dispatchNumber.trim();
        this.dispatchStatus = DispatchStatus.DISPATCHED;
        this.dispatchedAt = dispatchedAt != null ? dispatchedAt : Instant.now();
        this.dispatchedByUserId = dispatchedByUserId;
        this.totalDispatchedQuantity = totalDispatchedQuantity;
        this.carrierReference = carrierReference;
        this.notes = notes;
    }

    public UUID getFulfillmentId() {
        return fulfillmentId;
    }

    public String getDispatchNumber() {
        return dispatchNumber;
    }

    public DispatchStatus getDispatchStatus() {
        return dispatchStatus;
    }

    public Instant getDispatchedAt() {
        return dispatchedAt;
    }

    public UUID getDispatchedByUserId() {
        return dispatchedByUserId;
    }

    public BigDecimal getTotalDispatchedQuantity() {
        return totalDispatchedQuantity;
    }

    public String getCarrierReference() {
        return carrierReference;
    }

    public String getNotes() {
        return notes;
    }
}

