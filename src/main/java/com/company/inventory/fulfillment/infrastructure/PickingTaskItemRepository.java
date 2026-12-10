package com.company.inventory.fulfillment.infrastructure;

import com.company.inventory.fulfillment.domain.PickingTaskItemEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

interface PickingTaskItemRepository extends JpaRepository<PickingTaskItemEntity, UUID> {

    List<PickingTaskItemEntity> findAllByCompanyIdAndFulfillmentIdOrderByCreatedAtAsc(
            UUID companyId,
            UUID fulfillmentId
    );

    List<PickingTaskItemEntity> findAllByCompanyIdAndOrderItemIdIn(
            UUID companyId,
            Collection<UUID> orderItemIds
    );
}

