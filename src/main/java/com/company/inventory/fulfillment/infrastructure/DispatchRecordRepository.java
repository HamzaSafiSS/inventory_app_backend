package com.company.inventory.fulfillment.infrastructure;

import com.company.inventory.fulfillment.domain.DispatchRecordEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

interface DispatchRecordRepository extends JpaRepository<DispatchRecordEntity, UUID> {

    boolean existsByCompanyIdAndDispatchNumberIgnoreCase(UUID companyId, String dispatchNumber);

    Optional<DispatchRecordEntity> findByCompanyIdAndFulfillmentId(UUID companyId, UUID fulfillmentId);
}

