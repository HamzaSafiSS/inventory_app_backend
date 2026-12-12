package com.company.inventory.returns.infrastructure;

import com.company.inventory.returns.domain.ReturnInspectionEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

interface ReturnInspectionRepository extends JpaRepository<ReturnInspectionEntity, UUID> {

    List<ReturnInspectionEntity> findAllByCompanyIdAndReturnItemIdOrderByInspectedAtAsc(
            UUID companyId,
            UUID returnItemId
    );

    boolean existsByCompanyIdAndReturnItemId(UUID companyId, UUID returnItemId);
}
