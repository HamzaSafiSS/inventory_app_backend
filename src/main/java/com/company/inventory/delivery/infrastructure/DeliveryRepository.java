package com.company.inventory.delivery.infrastructure;

import com.company.inventory.delivery.domain.DeliveryEntity;
import com.company.inventory.delivery.domain.DeliveryStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface DeliveryRepository
        extends JpaRepository<DeliveryEntity, UUID>, JpaSpecificationExecutor<DeliveryEntity> {

    boolean existsByCompanyIdAndDeliveryNumberIgnoreCase(UUID companyId, String deliveryNumber);

    boolean existsByCompanyIdAndTrackingNumberIgnoreCase(UUID companyId, String trackingNumber);

    boolean existsByCompanyIdAndFulfillmentIdAndDeliveryStatusNotIn(
            UUID companyId,
            UUID fulfillmentId,
            Collection<DeliveryStatus> excludedStatuses
    );

    Optional<DeliveryEntity> findByIdAndCompanyId(UUID id, UUID companyId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT d FROM DeliveryEntity d WHERE d.id = :id AND d.companyId = :companyId")
    Optional<DeliveryEntity> findByIdAndCompanyIdForUpdate(
            @Param("id") UUID id,
            @Param("companyId") UUID companyId
    );

    List<DeliveryEntity> findAllByCompanyIdAndSalesOrderIdOrderByCreatedAtAsc(UUID companyId, UUID salesOrderId);
}

