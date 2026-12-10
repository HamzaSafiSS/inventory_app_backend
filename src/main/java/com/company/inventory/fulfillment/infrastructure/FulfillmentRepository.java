package com.company.inventory.fulfillment.infrastructure;

import com.company.inventory.fulfillment.domain.FulfillmentEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface FulfillmentRepository
        extends JpaRepository<FulfillmentEntity, UUID>, JpaSpecificationExecutor<FulfillmentEntity> {

    boolean existsByCompanyIdAndFulfillmentNumberIgnoreCase(UUID companyId, String fulfillmentNumber);

    Optional<FulfillmentEntity> findByIdAndCompanyId(UUID id, UUID companyId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT f FROM FulfillmentEntity f WHERE f.id = :id AND f.companyId = :companyId")
    Optional<FulfillmentEntity> findByIdAndCompanyIdForUpdate(
            @Param("id") UUID id,
            @Param("companyId") UUID companyId
    );

    List<FulfillmentEntity> findAllByCompanyIdAndSalesOrderIdOrderByCreatedAtAsc(UUID companyId, UUID salesOrderId);
}

