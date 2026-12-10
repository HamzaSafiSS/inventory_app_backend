package com.company.inventory.fulfillment.infrastructure;

import com.company.inventory.fulfillment.domain.FulfillmentStatusHistoryEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

interface FulfillmentStatusHistoryRepository extends JpaRepository<FulfillmentStatusHistoryEntity, UUID> {

    List<FulfillmentStatusHistoryEntity> findAllByCompanyIdAndFulfillmentIdOrderByOccurredAtAsc(
            UUID companyId,
            UUID fulfillmentId
    );
}

