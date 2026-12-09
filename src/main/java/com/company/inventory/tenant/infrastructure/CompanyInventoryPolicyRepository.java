package com.company.inventory.tenant.infrastructure;

import com.company.inventory.tenant.domain.CompanyInventoryPolicyEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

interface CompanyInventoryPolicyRepository extends JpaRepository<CompanyInventoryPolicyEntity, UUID> {

    Optional<CompanyInventoryPolicyEntity> findByCompanyId(UUID companyId);
}

