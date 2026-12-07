package com.company.inventory.organization.infrastructure;

import com.company.inventory.organization.domain.OrganizationStatus;
import com.company.inventory.organization.domain.WarehouseEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface WarehouseRepository extends JpaRepository<WarehouseEntity, UUID> {

    List<WarehouseEntity> findAllByCompanyIdOrderByWarehouseCodeAsc(UUID companyId);

    List<WarehouseEntity> findAllByCompanyIdAndBranchIdOrderByWarehouseCodeAsc(UUID companyId, UUID branchId);

    List<WarehouseEntity> findAllByCompanyIdAndIdInOrderByWarehouseCodeAsc(UUID companyId, Collection<UUID> ids);

    List<WarehouseEntity> findAllByCompanyIdAndBranchIdInAndStatus(
            UUID companyId,
            Collection<UUID> branchIds,
            OrganizationStatus status
    );

    Optional<WarehouseEntity> findByIdAndCompanyId(UUID id, UUID companyId);

    boolean existsByCompanyIdAndWarehouseCodeIgnoreCase(UUID companyId, String warehouseCode);

    long countByCompanyId(UUID companyId);
}

