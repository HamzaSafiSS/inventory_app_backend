package com.company.inventory.customer.domain;

import com.company.inventory.common.domain.TenantScopedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "customer_addresses")
public class CustomerAddressEntity extends TenantScopedEntity {

    @Column(name = "customer_id", nullable = false)
    private UUID customerId;

    @Enumerated(EnumType.STRING)
    @Column(name = "address_type", nullable = false, length = 30)
    private CustomerAddressType addressType;

    @Column(name = "country", nullable = false, length = 100)
    private String country;

    @Column(name = "region", length = 100)
    private String region;

    @Column(name = "city", nullable = false, length = 100)
    private String city;

    @Column(name = "sub_city", length = 100)
    private String subCity;

    @Column(name = "street", length = 200)
    private String street;

    @Column(name = "address_description", columnDefinition = "TEXT")
    private String addressDescription;

    @Column(name = "is_default", nullable = false)
    private boolean isDefault;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private CustomerRecordStatus status;

    protected CustomerAddressEntity() {
    }

    public CustomerAddressEntity(
            UUID companyId,
            UUID customerId,
            CustomerAddressType addressType,
            String country,
            String region,
            String city,
            String subCity,
            String street,
            String addressDescription,
            boolean isDefault
    ) {
        assignCompanyId(companyId);
        this.customerId = Objects.requireNonNull(customerId, "customerId is required");
        this.addressType = addressType != null ? addressType : CustomerAddressType.DELIVERY;
        this.country = country != null && !country.isBlank() ? country.trim() : "Ethiopia";
        this.region = region;
        this.city = Objects.requireNonNull(city, "city is required");
        this.subCity = subCity;
        this.street = street;
        this.addressDescription = addressDescription;
        this.isDefault = isDefault;
        this.status = CustomerRecordStatus.ACTIVE;
    }

    public void update(
            CustomerAddressType addressType,
            String country,
            String region,
            String city,
            String subCity,
            String street,
            String addressDescription,
            Boolean isDefault,
            CustomerRecordStatus status
    ) {
        if (addressType != null) {
            this.addressType = addressType;
        }
        if (country != null && !country.isBlank()) {
            this.country = country.trim();
        }
        if (region != null) {
            this.region = trimToNull(region);
        }
        if (city != null && !city.isBlank()) {
            this.city = city.trim();
        }
        if (subCity != null) {
            this.subCity = trimToNull(subCity);
        }
        if (street != null) {
            this.street = trimToNull(street);
        }
        if (addressDescription != null) {
            this.addressDescription = trimToNull(addressDescription);
        }
        if (isDefault != null) {
            this.isDefault = isDefault;
        }
        if (status != null) {
            this.status = status;
            if (status == CustomerRecordStatus.INACTIVE) {
                this.isDefault = false;
            }
        }
    }

    public void clearDefault() {
        this.isDefault = false;
    }

    private String trimToNull(String value) {
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    public UUID getCustomerId() {
        return customerId;
    }

    public CustomerAddressType getAddressType() {
        return addressType;
    }

    public String getCountry() {
        return country;
    }

    public String getRegion() {
        return region;
    }

    public String getCity() {
        return city;
    }

    public String getSubCity() {
        return subCity;
    }

    public String getStreet() {
        return street;
    }

    public String getAddressDescription() {
        return addressDescription;
    }

    public boolean isDefault() {
        return isDefault;
    }

    public CustomerRecordStatus getStatus() {
        return status;
    }
}

