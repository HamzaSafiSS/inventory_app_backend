package com.company.inventory.tenant.infrastructure;

import com.company.inventory.tenant.domain.CompanySettingEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface CompanySettingRepository extends JpaRepository<CompanySettingEntity, UUID> {

    List<CompanySettingEntity> findAllByCompanyIdOrderBySettingCategoryAscSettingKeyAsc(UUID companyId);

    List<CompanySettingEntity> findAllByCompanyIdAndSettingCategoryOrderBySettingKeyAsc(
            UUID companyId,
            String settingCategory
    );

    Optional<CompanySettingEntity> findByCompanyIdAndSettingCategoryAndSettingKey(
            UUID companyId,
            String settingCategory,
            String settingKey
    );
}

