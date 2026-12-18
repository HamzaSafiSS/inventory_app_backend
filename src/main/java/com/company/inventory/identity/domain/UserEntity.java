package com.company.inventory.identity.domain;

import com.company.inventory.common.domain.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(name = "users")
public class UserEntity extends BaseEntity {

    @Column(name = "full_name", nullable = false, length = 150)
    private String fullName;

    @Column(name = "email", nullable = false, length = 255)
    private String email;

    @Column(name = "phone_number", length = 32)
    private String phoneNumber;

    @Column(name = "password_hash", length = 255)
    private String passwordHash;

    @Enumerated(EnumType.STRING)
    @Column(name = "account_status", nullable = false, length = 30)
    private AccountStatus accountStatus;

    @Column(name = "is_email_verified", nullable = false)
    private boolean emailVerified;

    @Column(name = "is_phone_verified", nullable = false)
    private boolean phoneVerified;

    @Column(name = "is_company_owner", nullable = false)
    private boolean companyOwner;

    @Column(name = "failed_login_attempts", nullable = false)
    private int failedLoginAttempts;

    @Column(name = "locked_until")
    private Instant lockedUntil;

    @Column(name = "last_login_at")
    private Instant lastLoginAt;

    @Column(name = "password_changed_at")
    private Instant passwordChangedAt;

    protected UserEntity() {
    }

    public UserEntity(
            String fullName,
            String email,
            String phoneNumber,
            String passwordHash,
            AccountStatus accountStatus,
            boolean emailVerified
    ) {
        this(fullName, email, phoneNumber, passwordHash, accountStatus, emailVerified, false);
    }

    public UserEntity(
            String fullName,
            String email,
            String phoneNumber,
            String passwordHash,
            AccountStatus accountStatus,
            boolean emailVerified,
            boolean companyOwner
    ) {
        this.fullName = fullName;
        this.email = email;
        this.phoneNumber = phoneNumber;
        this.passwordHash = passwordHash;
        this.accountStatus = accountStatus;
        this.emailVerified = emailVerified;
        this.phoneVerified = false;
        this.companyOwner = companyOwner;
        this.failedLoginAttempts = 0;
        if (passwordHash != null) {
            this.passwordChangedAt = Instant.now();
        }
    }

    public boolean isCurrentlyLocked(Instant now) {
        return lockedUntil != null && lockedUntil.isAfter(now);
    }

    public int recordFailedLogin(Instant now, int maxAttempts, long lockoutMinutes) {
        this.failedLoginAttempts++;
        if (this.failedLoginAttempts >= maxAttempts) {
            this.lockedUntil = now.plusSeconds(lockoutMinutes * 60L);
        }
        return this.failedLoginAttempts;
    }

    public void resetFailedLogins(Instant loginTime) {
        this.failedLoginAttempts = 0;
        this.lockedUntil = null;
        this.lastLoginAt = loginTime;
    }

    public void activateWithPassword(String newPasswordHash, String updatedFullName, Instant now) {
        if (updatedFullName != null && !updatedFullName.isBlank()) {
            this.fullName = updatedFullName.trim();
        }
        if (newPasswordHash != null) {
            this.passwordHash = newPasswordHash;
            this.passwordChangedAt = now;
        }
        this.accountStatus = AccountStatus.ACTIVE;
        this.emailVerified = true;
        this.failedLoginAttempts = 0;
        this.lockedUntil = null;
    }

    public void updatePassword(String newPasswordHash, Instant now) {
        this.passwordHash = newPasswordHash;
        this.passwordChangedAt = now;
        this.failedLoginAttempts = 0;
        this.lockedUntil = null;
    }

    public void updateProfile(String fullName, String phoneNumber) {
        if (fullName != null && !fullName.isBlank()) {
            this.fullName = fullName.trim();
        }
        if (phoneNumber != null) {
            String trimmed = phoneNumber.trim();
            this.phoneNumber = trimmed.isEmpty() ? null : trimmed;
        }
    }

    public void updateStatus(AccountStatus newStatus) {
        this.accountStatus = newStatus;
    }

    public String getFullName() {
        return fullName;
    }

    public String getEmail() {
        return email;
    }

    public String getPhoneNumber() {
        return phoneNumber;
    }

    public String getPasswordHash() {
        return passwordHash;
    }

    public AccountStatus getAccountStatus() {
        return accountStatus;
    }

    public boolean isEmailVerified() {
        return emailVerified;
    }

    public boolean isPhoneVerified() {
        return phoneVerified;
    }

    public boolean isCompanyOwner() {
        return companyOwner;
    }

    public int getFailedLoginAttempts() {
        return failedLoginAttempts;
    }

    public Instant getLockedUntil() {
        return lockedUntil;
    }

    public Instant getLastLoginAt() {
        return lastLoginAt;
    }

    public Instant getPasswordChangedAt() {
        return passwordChangedAt;
    }
}

