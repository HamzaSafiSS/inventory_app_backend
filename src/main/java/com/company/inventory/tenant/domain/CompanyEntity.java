package com.company.inventory.tenant.domain;

import com.company.inventory.common.domain.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

@Entity
@Table(name = "companies")
public class CompanyEntity extends BaseEntity {

    @Column(name = "company_code", nullable = false, length = 50, unique = true)
    private String companyCode;

    @Column(name = "company_name", nullable = false, length = 200)
    private String companyName;

    @Column(name = "legal_name", length = 200)
    private String legalName;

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

    @Column(name = "default_currency", nullable = false, length = 3)
    private String defaultCurrency;

    @Column(name = "default_language", nullable = false, length = 10)
    private String defaultLanguage;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private CompanyStatus status;

    protected CompanyEntity() {
    }

    public CompanyEntity(
            String companyCode,
            String companyName,
            String legalName,
            String businessRegistrationNumber,
            String taxIdentificationNumber,
            String email,
            String phoneNumber,
            String address,
            String defaultCurrency,
            String defaultLanguage
    ) {
        this.companyCode = companyCode;
        this.companyName = companyName;
        this.legalName = legalName;
        this.businessRegistrationNumber = businessRegistrationNumber;
        this.taxIdentificationNumber = taxIdentificationNumber;
        this.email = email;
        this.phoneNumber = phoneNumber;
        this.address = address;
        this.defaultCurrency = defaultCurrency != null && !defaultCurrency.isBlank() ? defaultCurrency : "ETB";
        this.defaultLanguage = defaultLanguage != null && !defaultLanguage.isBlank() ? defaultLanguage : "en";
        this.status = CompanyStatus.ACTIVE;
    }

    public void updateProfile(
            String companyName,
            String legalName,
            String businessRegistrationNumber,
            String taxIdentificationNumber,
            String email,
            String phoneNumber,
            String address,
            CompanyStatus status
    ) {
        if (companyName != null && !companyName.isBlank()) {
            this.companyName = companyName.trim();
        }
        if (legalName != null) {
            this.legalName = legalName.trim();
        }
        if (businessRegistrationNumber != null) {
            this.businessRegistrationNumber = businessRegistrationNumber.trim();
        }
        if (taxIdentificationNumber != null) {
            this.taxIdentificationNumber = taxIdentificationNumber.trim();
        }
        if (email != null) {
            this.email = email.trim();
        }
        if (phoneNumber != null) {
            this.phoneNumber = phoneNumber.trim();
        }
        if (address != null) {
            this.address = address.trim();
        }
        if (status != null) {
            this.status = status;
        }
    }

    public void updateLocalization(String defaultCurrency, String defaultLanguage) {
        if (defaultCurrency != null && !defaultCurrency.isBlank()) {
            this.defaultCurrency = defaultCurrency.trim().toUpperCase(java.util.Locale.ROOT);
        }
        if (defaultLanguage != null && !defaultLanguage.isBlank()) {
            this.defaultLanguage = defaultLanguage.trim().toLowerCase(java.util.Locale.ROOT);
        }
    }

    public String getCompanyCode() {
        return companyCode;
    }

    public String getCompanyName() {
        return companyName;
    }

    public String getLegalName() {
        return legalName;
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

    public String getDefaultCurrency() {
        return defaultCurrency;
    }

    public String getDefaultLanguage() {
        return defaultLanguage;
    }

    public CompanyStatus getStatus() {
        return status;
    }
}

