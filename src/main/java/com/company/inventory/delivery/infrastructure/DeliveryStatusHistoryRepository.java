package com.company.inventory.delivery.infrastructure;

import com.company.inventory.delivery.domain.DeliveryStatusHistoryEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

interface DeliveryStatusHistoryRepository extends JpaRepository<DeliveryStatusHistoryEntity, UUID> {

    List<DeliveryStatusHistoryEntity> findAllByCompanyIdAndDeliveryIdOrderByOccurredAtAsc(
            UUID companyId,
            UUID deliveryId
    );
}

