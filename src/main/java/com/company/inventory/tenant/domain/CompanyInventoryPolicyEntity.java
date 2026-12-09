package com.company.inventory.tenant.domain;

import com.company.inventory.common.domain.TenantScopedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "company_inventory_policies")
public class CompanyInventoryPolicyEntity extends TenantScopedEntity {

    @Column(name = "online_reservation_duration_minutes", nullable = false)
    private Integer onlineReservationDurationMinutes;

    @Column(name = "reservation_expiry_conditions", columnDefinition = "TEXT")
    private String reservationExpiryConditions;

    @Enumerated(EnumType.STRING)
    @Column(name = "default_reservation_policy", nullable = false, length = 60)
    private ReservationPolicyType defaultReservationPolicy;

    @Column(name = "staff_order_auto_expire", nullable = false)
    private boolean staffOrderAutoExpire;

    protected CompanyInventoryPolicyEntity() {
    }

    public CompanyInventoryPolicyEntity(
            UUID companyId,
            Integer onlineReservationDurationMinutes,
            String reservationExpiryConditions,
            ReservationPolicyType defaultReservationPolicy,
            boolean staffOrderAutoExpire
    ) {
        assignCompanyId(companyId);
        this.onlineReservationDurationMinutes = Objects.requireNonNull(onlineReservationDurationMinutes);
        this.reservationExpiryConditions = reservationExpiryConditions;
        this.defaultReservationPolicy = Objects.requireNonNull(defaultReservationPolicy);
        this.staffOrderAutoExpire = staffOrderAutoExpire;
    }

    public void updatePolicy(
            Integer onlineReservationDurationMinutes,
            String reservationExpiryConditions,
            ReservationPolicyType defaultReservationPolicy,
            boolean staffOrderAutoExpire
    ) {
        this.onlineReservationDurationMinutes = Objects.requireNonNull(onlineReservationDurationMinutes);
        this.reservationExpiryConditions = reservationExpiryConditions;
        this.defaultReservationPolicy = Objects.requireNonNull(defaultReservationPolicy);
        this.staffOrderAutoExpire = staffOrderAutoExpire;
    }

    public Integer getOnlineReservationDurationMinutes() {
        return onlineReservationDurationMinutes;
    }

    public String getReservationExpiryConditions() {
        return reservationExpiryConditions;
    }

    public ReservationPolicyType getDefaultReservationPolicy() {
        return defaultReservationPolicy;
    }

    public boolean isStaffOrderAutoExpire() {
        return staffOrderAutoExpire;
    }
}

