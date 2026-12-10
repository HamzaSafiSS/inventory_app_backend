package com.company.inventory.fulfillment.infrastructure;

import com.company.inventory.fulfillment.domain.PickingTaskEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface PickingTaskRepository extends JpaRepository<PickingTaskEntity, UUID> {

    Optional<PickingTaskEntity> findByCompanyIdAndFulfillmentId(UUID companyId, UUID fulfillmentId);

    List<PickingTaskEntity> findAllByCompanyIdAndFulfillmentIdIn(UUID companyId, List<UUID> fulfillmentIds);
}

