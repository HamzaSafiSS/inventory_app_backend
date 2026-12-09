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
@Table(name = "customer_contacts")
public class CustomerContactEntity extends TenantScopedEntity {

    @Column(name = "customer_id", nullable = false)
    private UUID customerId;

    @Column(name = "contact_name", nullable = false, length = 150)
    private String contactName;

    @Column(name = "email", length = 255)
    private String email;

    @Column(name = "phone_number", length = 32)
    private String phoneNumber;

    @Column(name = "position", length = 100)
    private String position;

    @Column(name = "is_primary_contact", nullable = false)
    private boolean isPrimaryContact;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private CustomerRecordStatus status;

    protected CustomerContactEntity() {
    }

    public CustomerContactEntity(
            UUID companyId,
            UUID customerId,
            String contactName,
            String email,
            String phoneNumber,
            String position,
            boolean isPrimaryContact
    ) {
        assignCompanyId(companyId);
        this.customerId = Objects.requireNonNull(customerId, "customerId is required");
        this.contactName = Objects.requireNonNull(contactName, "contactName is required");
        this.email = email;
        this.phoneNumber = phoneNumber;
        this.position = position;
        this.isPrimaryContact = isPrimaryContact;
        this.status = CustomerRecordStatus.ACTIVE;
    }

    public void update(
            String contactName,
            String email,
            String phoneNumber,
            String position,
            Boolean isPrimaryContact,
            CustomerRecordStatus status
    ) {
        if (contactName != null && !contactName.isBlank()) {
            this.contactName = contactName.trim();
        }
        if (email != null) {
            this.email = trimToNull(email);
        }
        if (phoneNumber != null) {
            this.phoneNumber = trimToNull(phoneNumber);
        }
        if (position != null) {
            this.position = trimToNull(position);
        }
        if (isPrimaryContact != null) {
            this.isPrimaryContact = isPrimaryContact;
        }
        if (status != null) {
            this.status = status;
            if (status == CustomerRecordStatus.INACTIVE) {
                this.isPrimaryContact = false;
            }
        }
    }

    public void clearPrimaryContact() {
        this.isPrimaryContact = false;
    }

    private String trimToNull(String value) {
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    public UUID getCustomerId() {
        return customerId;
    }

    public String getContactName() {
        return contactName;
    }

    public String getEmail() {
        return email;
    }

    public String getPhoneNumber() {
        return phoneNumber;
    }

    public String getPosition() {
        return position;
    }

    public boolean isPrimaryContact() {
        return isPrimaryContact;
    }

    public CustomerRecordStatus getStatus() {
        return status;
    }
}

