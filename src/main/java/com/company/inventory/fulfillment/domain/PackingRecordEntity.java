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
@Table(name = "packing_records")
public class PackingRecordEntity extends TenantScopedEntity {

    @Column(name = "fulfillment_id", nullable = false)
    private UUID fulfillmentId;

    @Column(name = "package_reference", nullable = false, length = 100)
    private String packageReference;

    @Column(name = "package_description", columnDefinition = "TEXT")
    private String packageDescription;

    @Column(name = "package_weight", precision = MoneyConstants.DATABASE_PRECISION, scale = MoneyConstants.DATABASE_SCALE)
    private BigDecimal packageWeight;

    @Column(name = "weight_unit", length = 20)
    private String weightUnit;

    @Enumerated(EnumType.STRING)
    @Column(name = "packing_status", nullable = false, length = 30)
    private PackingStatus packingStatus;

    @Column(name = "packed_by_user_id")
    private UUID packedByUserId;

    @Column(name = "verified_by_user_id")
    private UUID verifiedByUserId;

    @Column(name = "packed_at", nullable = false)
    private Instant packedAt;

    @Column(name = "discrepancy_notes", columnDefinition = "TEXT")
    private String discrepancyNotes;

    protected PackingRecordEntity() {
    }

    public PackingRecordEntity(
            UUID companyId,
            UUID fulfillmentId,
            String packageReference,
            String packageDescription,
            BigDecimal packageWeight,
            String weightUnit,
            PackingStatus packingStatus,
            UUID packedByUserId,
            UUID verifiedByUserId,
            Instant packedAt,
            String discrepancyNotes
    ) {
        assignCompanyId(companyId);
        this.fulfillmentId = Objects.requireNonNull(fulfillmentId, "fulfillmentId is required");
        if (packageReference == null || packageReference.isBlank()) {
            throw new IllegalArgumentException("packageReference is required");
        }
        if (packageWeight != null && packageWeight.compareTo(BigDecimal.ZERO) < 0) {
            throw new BusinessRuleException("INVALID_WEIGHT", "packageWeight must be non-negative");
        }
        this.packageReference = packageReference.trim();
        this.packageDescription = packageDescription;
        this.packageWeight = packageWeight;
        this.weightUnit = weightUnit;
        this.packingStatus = packingStatus != null ? packingStatus : PackingStatus.PACKED;
        this.packedByUserId = packedByUserId;
        this.verifiedByUserId = verifiedByUserId;
        this.packedAt = packedAt != null ? packedAt : Instant.now();
        this.discrepancyNotes = discrepancyNotes;
    }

    public UUID getFulfillmentId() {
        return fulfillmentId;
    }

    public String getPackageReference() {
        return packageReference;
    }

    public String getPackageDescription() {
        return packageDescription;
    }

    public BigDecimal getPackageWeight() {
        return packageWeight;
    }

    public String getWeightUnit() {
        return weightUnit;
    }

    public PackingStatus getPackingStatus() {
        return packingStatus;
    }

    public UUID getPackedByUserId() {
        return packedByUserId;
    }

    public UUID getVerifiedByUserId() {
        return verifiedByUserId;
    }

    public Instant getPackedAt() {
        return packedAt;
    }

    public String getDiscrepancyNotes() {
        return discrepancyNotes;
    }
}

