package com.company.inventory.organization.infrastructure;

import com.company.inventory.organization.domain.BranchEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface BranchRepository extends JpaRepository<BranchEntity, UUID> {

    List<BranchEntity> findAllByCompanyIdOrderByBranchCodeAsc(UUID companyId);

    List<BranchEntity> findAllByCompanyIdAndIdInOrderByBranchCodeAsc(UUID companyId, Collection<UUID> ids);

    Optional<BranchEntity> findByIdAndCompanyId(UUID id, UUID companyId);

    boolean existsByCompanyIdAndBranchCodeIgnoreCase(UUID companyId, String branchCode);

    long countByCompanyId(UUID companyId);
}

