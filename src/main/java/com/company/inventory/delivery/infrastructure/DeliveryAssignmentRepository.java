package com.company.inventory.delivery.infrastructure;

import com.company.inventory.delivery.domain.DeliveryAssignmentEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

interface DeliveryAssignmentRepository extends JpaRepository<DeliveryAssignmentEntity, UUID> {

    List<DeliveryAssignmentEntity> findAllByCompanyIdAndDeliveryIdOrderByAssignedAtAsc(
            UUID companyId,
            UUID deliveryId
    );
}

