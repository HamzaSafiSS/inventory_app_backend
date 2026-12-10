package com.company.inventory.fulfillment.infrastructure;

import com.company.inventory.fulfillment.domain.PackingRecordEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

interface PackingRecordRepository extends JpaRepository<PackingRecordEntity, UUID> {

    List<PackingRecordEntity> findAllByCompanyIdAndFulfillmentIdOrderByPackedAtAsc(
            UUID companyId,
            UUID fulfillmentId
    );
}

