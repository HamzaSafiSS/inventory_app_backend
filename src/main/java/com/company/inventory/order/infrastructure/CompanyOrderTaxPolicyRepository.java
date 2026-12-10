package com.company.inventory.order.infrastructure;

import com.company.inventory.order.domain.CompanyOrderTaxPolicyEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

interface CompanyOrderTaxPolicyRepository extends JpaRepository<CompanyOrderTaxPolicyEntity, UUID> {

    Optional<CompanyOrderTaxPolicyEntity> findByCompanyId(UUID companyId);
}

