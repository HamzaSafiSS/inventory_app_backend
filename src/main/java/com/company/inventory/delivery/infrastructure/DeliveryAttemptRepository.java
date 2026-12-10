package com.company.inventory.delivery.infrastructure;

import com.company.inventory.delivery.domain.DeliveryAttemptEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

interface DeliveryAttemptRepository extends JpaRepository<DeliveryAttemptEntity, UUID> {

    List<DeliveryAttemptEntity> findAllByCompanyIdAndDeliveryIdOrderByAttemptNumberAsc(
            UUID companyId,
            UUID deliveryId
    );
}

