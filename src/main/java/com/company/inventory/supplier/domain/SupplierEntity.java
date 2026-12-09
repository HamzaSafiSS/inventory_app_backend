package com.company.inventory.supplier.domain;

import com.company.inventory.common.domain.TenantScopedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "suppliers")
public class SupplierEntity extends TenantScopedEntity {

    @Column(name = "supplier_code", length = 50)
    private String supplierCode;

    @Column(name = "supplier_name", nullable = false, length = 200)
    private String supplierName;

    @Column(name = "business_registration_number", length = 100)
    private String businessRegistrationNumber;

    @Column(name = "tax_identification_number", length = 100)
    private String taxIdentificationNumber;

    @Column(name = "email", length = 255)
    private String email;

    @Column(name = "phone_number", length = 32)
    private String phoneNumber;

    @Column(name = "address", columnDefinition = "TEXT")
    private String address;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private SupplierStatus status;

    protected SupplierEntity() {
    }

    public SupplierEntity(
            UUID companyId,
            String supplierCode,
            String supplierName,
            String businessRegistrationNumber,
            String taxIdentificationNumber,
            String email,
            String phoneNumber,
            String address
    ) {
        assignCompanyId(companyId);
        this.supplierCode = supplierCode;
        this.supplierName = Objects.requireNonNull(supplierName, "supplierName is required");
        this.businessRegistrationNumber = businessRegistrationNumber;
        this.taxIdentificationNumber = taxIdentificationNumber;
        this.email = email;
        this.phoneNumber = phoneNumber;
        this.address = address;
        this.status = SupplierStatus.ACTIVE;
    }

    public void update(
            String supplierCode,
            boolean clearSupplierCode,
            String supplierName,
            String businessRegistrationNumber,
            String taxIdentificationNumber,
            String email,
            String phoneNumber,
            String address,
            SupplierStatus status
    ) {
        if (clearSupplierCode) {
            this.supplierCode = null;
        } else if (supplierCode != null && !supplierCode.isBlank()) {
            this.supplierCode = supplierCode.trim();
        }
        if (supplierName != null && !supplierName.isBlank()) {
            this.supplierName = supplierName.trim();
        }
        if (businessRegistrationNumber != null) {
            this.businessRegistrationNumber = trimToNull(businessRegistrationNumber);
        }
        if (taxIdentificationNumber != null) {
            this.taxIdentificationNumber = trimToNull(taxIdentificationNumber);
        }
        if (email != null) {
            this.email = trimToNull(email);
        }
        if (phoneNumber != null) {
            this.phoneNumber = trimToNull(phoneNumber);
        }
        if (address != null) {
            this.address = trimToNull(address);
        }
        if (status != null) {
            this.status = status;
        }
    }

    private String trimToNull(String value) {
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    public String getSupplierCode() {
        return supplierCode;
    }

    public String getSupplierName() {
        return supplierName;
    }

    public String getBusinessRegistrationNumber() {
        return businessRegistrationNumber;
    }

    public String getTaxIdentificationNumber() {
        return taxIdentificationNumber;
    }

    public String getEmail() {
        return email;
    }

    public String getPhoneNumber() {
        return phoneNumber;
    }

    public String getAddress() {
        return address;
    }

    public SupplierStatus getStatus() {
        return status;
    }
}

