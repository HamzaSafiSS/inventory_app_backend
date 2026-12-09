package com.company.inventory.tenant.domain;

import com.company.inventory.common.domain.TenantScopedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "company_settings")
public class CompanySettingEntity extends TenantScopedEntity {

    @Column(name = "setting_category", nullable = false, length = 80)
    private String settingCategory;

    @Column(name = "setting_key", nullable = false, length = 120)
    private String settingKey;

    @Column(name = "setting_value", nullable = false, columnDefinition = "TEXT")
    private String settingValue;

    @Column(name = "description", columnDefinition = "TEXT")
    private String description;

    @Column(name = "updated_by_user_id")
    private UUID updatedByUserId;

    protected CompanySettingEntity() {
    }

    public CompanySettingEntity(
            UUID companyId,
            String settingCategory,
            String settingKey,
            String settingValue,
            String description,
            UUID updatedByUserId
    ) {
        assignCompanyId(companyId);
        this.settingCategory = Objects.requireNonNull(settingCategory, "settingCategory is required");
        this.settingKey = Objects.requireNonNull(settingKey, "settingKey is required");
        this.settingValue = Objects.requireNonNull(settingValue, "settingValue is required");
        this.description = description;
        this.updatedByUserId = updatedByUserId;
    }

    public void updateSetting(String settingValue, String description, UUID updatedByUserId) {
        this.settingValue = Objects.requireNonNull(settingValue, "settingValue is required");
        this.description = description;
        this.updatedByUserId = updatedByUserId;
    }

    public String getSettingCategory() {
        return settingCategory;
    }

    public String getSettingKey() {
        return settingKey;
    }

    public String getSettingValue() {
        return settingValue;
    }

    public String getDescription() {
        return description;
    }

    public UUID getUpdatedByUserId() {
        return updatedByUserId;
    }
}

