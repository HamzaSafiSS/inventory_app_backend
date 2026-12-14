package com.company.inventory.tenant.infrastructure;

import com.company.inventory.tenant.domain.CompanyEntity;
import com.company.inventory.tenant.domain.CompanyStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface CompanyRepository extends JpaRepository<CompanyEntity, UUID>, JpaSpecificationExecutor<CompanyEntity> {

    boolean existsByCompanyCodeIgnoreCase(String companyCode);

    Optional<CompanyEntity> findByCompanyCodeIgnoreCase(String companyCode);

    @Query("SELECT c.id FROM CompanyEntity c WHERE c.status = :status ORDER BY c.createdAt ASC")
    List<UUID> findIdsByStatus(@Param("status") CompanyStatus status);
}
