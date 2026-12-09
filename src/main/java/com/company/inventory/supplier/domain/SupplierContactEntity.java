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
@Table(name = "supplier_contacts")
public class SupplierContactEntity extends TenantScopedEntity {

    @Column(name = "supplier_id", nullable = false)
    private UUID supplierId;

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
    private SupplierStatus status;

    protected SupplierContactEntity() {
    }

    public SupplierContactEntity(
            UUID companyId,
            UUID supplierId,
            String contactName,
            String email,
            String phoneNumber,
            String position,
            boolean isPrimaryContact
    ) {
        assignCompanyId(companyId);
        this.supplierId = Objects.requireNonNull(supplierId, "supplierId is required");
        this.contactName = Objects.requireNonNull(contactName, "contactName is required");
        this.email = email;
        this.phoneNumber = phoneNumber;
        this.position = position;
        this.isPrimaryContact = isPrimaryContact;
        this.status = SupplierStatus.ACTIVE;
    }

    public void update(
            String contactName,
            String email,
            String phoneNumber,
            String position,
            Boolean isPrimaryContact,
            SupplierStatus status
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
            if (status == SupplierStatus.INACTIVE) {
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

    public UUID getSupplierId() {
        return supplierId;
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

    public SupplierStatus getStatus() {
        return status;
    }
}

