package com.company.inventory.organization.infrastructure;

import com.company.inventory.organization.domain.LocationAssignmentEntity;
import com.company.inventory.organization.domain.LocationAssignmentType;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface LocationAssignmentRepository extends JpaRepository<LocationAssignmentEntity, UUID> {

    List<LocationAssignmentEntity> findAllByCompanyIdAndMembershipIdOrderByCreatedAtAsc(UUID companyId, UUID membershipId);

    List<LocationAssignmentEntity> findAllByCompanyIdOrderByCreatedAtAsc(UUID companyId);

    Optional<LocationAssignmentEntity> findByIdAndCompanyId(UUID id, UUID companyId);

    boolean existsByMembershipIdAndAssignmentTypeAndBranchId(UUID membershipId, LocationAssignmentType type, UUID branchId);

    boolean existsByMembershipIdAndAssignmentTypeAndWarehouseId(UUID membershipId, LocationAssignmentType type, UUID warehouseId);
}

