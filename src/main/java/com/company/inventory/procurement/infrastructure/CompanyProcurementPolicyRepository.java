package com.company.inventory.procurement.infrastructure;

import com.company.inventory.procurement.domain.CompanyProcurementPolicyEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

interface CompanyProcurementPolicyRepository extends JpaRepository<CompanyProcurementPolicyEntity, UUID> {

    Optional<CompanyProcurementPolicyEntity> findByCompanyId(UUID companyId);
}

