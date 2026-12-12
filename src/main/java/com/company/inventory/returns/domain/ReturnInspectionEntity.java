package com.company.inventory.returns.domain;

import com.company.inventory.common.domain.AppendOnlyEntity;
import com.company.inventory.common.domain.MoneyConstants;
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
@Table(name = "return_inspections")
public class ReturnInspectionEntity extends AppendOnlyEntity {

    @Column(name = "company_id", nullable = false, updatable = false)
    private UUID companyId;

    @Column(name = "return_item_id", nullable = false, updatable = false)
    private UUID returnItemId;

    @Column(name = "inspected_by_user_id", updatable = false)
    private UUID inspectedByUserId;

    @Enumerated(EnumType.STRING)
    @Column(name = "inspection_status", nullable = false, length = 30)
    private InspectionStatus inspectionStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "disposition", nullable = false, length = 30)
    private Disposition disposition;

    @Column(name = "accepted_quantity", nullable = false, precision = MoneyConstants.DATABASE_PRECISION, scale = MoneyConstants.DATABASE_SCALE)
    private BigDecimal acceptedQuantity;

    @Column(name = "damaged_quantity", nullable = false, precision = MoneyConstants.DATABASE_PRECISION, scale = MoneyConstants.DATABASE_SCALE)
    private BigDecimal damagedQuantity;

    @Column(name = "quarantined_quantity", nullable = false, precision = MoneyConstants.DATABASE_PRECISION, scale = MoneyConstants.DATABASE_SCALE)
    private BigDecimal quarantinedQuantity;

    @Column(name = "rejected_quantity", nullable = false, precision = MoneyConstants.DATABASE_PRECISION, scale = MoneyConstants.DATABASE_SCALE)
    private BigDecimal rejectedQuantity;

    @Column(name = "inspection_notes", columnDefinition = "TEXT")
    private String inspectionNotes;

    @Column(name = "inspected_at", nullable = false)
    private Instant inspectedAt;

    protected ReturnInspectionEntity() {
    }

    public ReturnInspectionEntity(
            UUID companyId,
            UUID returnItemId,
            UUID inspectedByUserId,
            Disposition disposition,
            BigDecimal acceptedQuantity,
            BigDecimal damagedQuantity,
            BigDecimal quarantinedQuantity,
            BigDecimal rejectedQuantity,
            String inspectionNotes,
            Instant inspectedAt
    ) {
        this.companyId = Objects.requireNonNull(companyId, "companyId is required");
        this.returnItemId = Objects.requireNonNull(returnItemId, "returnItemId is required");
        this.inspectedByUserId = inspectedByUserId;
        this.disposition = Objects.requireNonNull(disposition, "disposition is required");
        this.acceptedQuantity = nonNegative(acceptedQuantity, "acceptedQuantity");
        this.damagedQuantity = nonNegative(damagedQuantity, "damagedQuantity");
        this.quarantinedQuantity = nonNegative(quarantinedQuantity, "quarantinedQuantity");
        this.rejectedQuantity = nonNegative(rejectedQuantity, "rejectedQuantity");
        BigDecimal total = this.acceptedQuantity
                .add(this.damagedQuantity)
                .add(this.quarantinedQuantity)
                .add(this.rejectedQuantity);
        if (total.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessRuleException(
                    "INVALID_INSPECTION_QUANTITY",
                    "Inspection must record at least one disposed quantity"
            );
        }
        this.inspectionStatus = InspectionStatus.COMPLETED;
        this.inspectionNotes = inspectionNotes;
        this.inspectedAt = inspectedAt != null ? inspectedAt : Instant.now();
    }

    private static BigDecimal nonNegative(BigDecimal raw, String fieldName) {
        BigDecimal value = MoneyConstants.normalizeStorageAmount(raw != null ? raw : BigDecimal.ZERO);
        if (value.compareTo(BigDecimal.ZERO) < 0) {
            throw new BusinessRuleException("INVALID_QUANTITY", fieldName + " must not be negative");
        }
        return value;
    }

    public UUID getCompanyId() {
        return companyId;
    }

    public UUID getReturnItemId() {
        return returnItemId;
    }

    public UUID getInspectedByUserId() {
        return inspectedByUserId;
    }

    public InspectionStatus getInspectionStatus() {
        return inspectionStatus;
    }

    public Disposition getDisposition() {
        return disposition;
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

    public String getInspectionNotes() {
        return inspectionNotes;
    }

    public Instant getInspectedAt() {
        return inspectedAt;
    }
}
