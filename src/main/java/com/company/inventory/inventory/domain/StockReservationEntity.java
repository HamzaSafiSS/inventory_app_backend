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
@Table(name = "stock_reservations")
public class StockReservationEntity extends TenantScopedEntity {

    @Column(name = "reservation_reference", nullable = false, length = 120)
    private String reservationReference;

    @Enumerated(EnumType.STRING)
    @Column(name = "reference_type", nullable = false, length = 40)
    private ReservationReferenceType referenceType;

    @Column(name = "reference_id")
    private UUID referenceId;

    @Column(name = "reservation_policy", nullable = false, length = 60)
    private String reservationPolicy;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private ReservationStatus status;

    @Column(name = "expires_at")
    private Instant expiresAt;

    @Column(name = "released_at")
    private Instant releasedAt;

    @Column(name = "release_reason", columnDefinition = "TEXT")
    private String releaseReason;

    protected StockReservationEntity() {
    }

    public StockReservationEntity(
            UUID companyId,
            String reservationReference,
            ReservationReferenceType referenceType,
            UUID referenceId,
            String reservationPolicy,
            Instant expiresAt
    ) {
        assignCompanyId(companyId);
        this.reservationReference = Objects.requireNonNull(reservationReference, "reservationReference is required").trim();
        this.referenceType = Objects.requireNonNull(referenceType, "referenceType is required");
        this.referenceId = referenceId;
        this.reservationPolicy = Objects.requireNonNull(reservationPolicy, "reservationPolicy is required");
        this.status = ReservationStatus.ACTIVE;
        this.expiresAt = expiresAt;
    }

    public void markReleased(String reason, Instant now) {
        if (this.status != ReservationStatus.ACTIVE && this.status != ReservationStatus.PARTIALLY_FULFILLED) {
            throw new BusinessRuleException(
                    "RESERVATION_NOT_RELEASABLE",
                    "Only ACTIVE or PARTIALLY_FULFILLED reservations can be released"
            );
        }
        this.status = ReservationStatus.RELEASED;
        this.releasedAt = now != null ? now : Instant.now();
        this.releaseReason = reason;
    }

    public void markExpired(Instant now) {
        if (this.status != ReservationStatus.ACTIVE && this.status != ReservationStatus.PARTIALLY_FULFILLED) {
            return;
        }
        this.status = ReservationStatus.EXPIRED;
        this.releasedAt = now != null ? now : Instant.now();
        this.releaseReason = "Reservation expired";
    }

    public void updateFulfillmentProgress(boolean allItemsFulfilled) {
        this.status = allItemsFulfilled ? ReservationStatus.FULFILLED : ReservationStatus.PARTIALLY_FULFILLED;
    }

    public String getReservationReference() {
        return reservationReference;
    }

    public ReservationReferenceType getReferenceType() {
        return referenceType;
    }

    public UUID getReferenceId() {
        return referenceId;
    }

    public String getReservationPolicy() {
        return reservationPolicy;
    }

    public ReservationStatus getStatus() {
        return status;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public Instant getReleasedAt() {
        return releasedAt;
    }

    public String getReleaseReason() {
        return releaseReason;
    }
}

