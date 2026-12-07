package com.company.inventory.tenant.infrastructure;

import com.company.inventory.tenant.domain.CompanyEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.Optional;
import java.util.UUID;

interface CompanyRepository extends JpaRepository<CompanyEntity, UUID>, JpaSpecificationExecutor<CompanyEntity> {

    boolean existsByCompanyCodeIgnoreCase(String companyCode);

    Optional<CompanyEntity> findByCompanyCodeIgnoreCase(String companyCode);
}

