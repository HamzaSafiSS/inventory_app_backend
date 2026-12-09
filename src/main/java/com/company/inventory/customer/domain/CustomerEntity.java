package com.company.inventory.customer.domain;

import com.company.inventory.common.domain.TenantScopedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.util.UUID;

@Entity
@Table(name = "customers")
public class CustomerEntity extends TenantScopedEntity {

    @Enumerated(EnumType.STRING)
    @Column(name = "customer_type", nullable = false, length = 30)
    private CustomerType customerType;

    @Column(name = "customer_name", nullable = false, length = 200)
    private String customerName;

    @Column(name = "email", length = 255)
    private String email;

    @Column(name = "phone_number", length = 32)
    private String phoneNumber;

    @Column(name = "tax_identification_number", length = 100)
    private String taxIdentificationNumber;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private CustomerStatus status;

    protected CustomerEntity() {
    }

    public CustomerEntity(
            UUID companyId,
            CustomerType customerType,
            String customerName,
            String email,
            String phoneNumber,
            String taxIdentificationNumber
    ) {
        assignCompanyId(companyId);
        this.customerType = customerType != null ? customerType : CustomerType.INDIVIDUAL;
        this.customerName = customerName;
        this.email = email;
        this.phoneNumber = phoneNumber;
        this.taxIdentificationNumber = taxIdentificationNumber;
        this.status = CustomerStatus.ACTIVE;
    }

    public void update(
            CustomerType customerType,
            String customerName,
            String email,
            String phoneNumber,
            String taxIdentificationNumber,
            CustomerStatus status
    ) {
        if (customerType != null) {
            this.customerType = customerType;
        }
        if (customerName != null && !customerName.isBlank()) {
            this.customerName = customerName.trim();
        }
        if (email != null) {
            String trimmed = email.trim();
            this.email = trimmed.isEmpty() ? null : trimmed;
        }
        if (phoneNumber != null) {
            String trimmed = phoneNumber.trim();
            this.phoneNumber = trimmed.isEmpty() ? null : trimmed;
        }
        if (taxIdentificationNumber != null) {
            String trimmed = taxIdentificationNumber.trim();
            this.taxIdentificationNumber = trimmed.isEmpty() ? null : trimmed;
        }
        if (status != null) {
            this.status = status;
        }
    }

    public CustomerType getCustomerType() {
        return customerType;
    }

    public String getCustomerName() {
        return customerName;
    }

    public String getEmail() {
        return email;
    }

    public String getPhoneNumber() {
        return phoneNumber;
    }

    public String getTaxIdentificationNumber() {
        return taxIdentificationNumber;
    }

    public CustomerStatus getStatus() {
        return status;
    }
}

