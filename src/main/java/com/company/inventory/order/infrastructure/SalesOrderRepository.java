package com.company.inventory.order.infrastructure;

import com.company.inventory.order.domain.SalesOrderEntity;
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

interface SalesOrderRepository
        extends JpaRepository<SalesOrderEntity, UUID>, JpaSpecificationExecutor<SalesOrderEntity> {

    boolean existsByCompanyIdAndOrderNumberIgnoreCase(UUID companyId, String orderNumber);

    boolean existsByCompanyIdAndExternalSourceNameIgnoreCaseAndExternalOrderReferenceIgnoreCase(
            UUID companyId,
            String externalSourceName,
            String externalOrderReference
    );

    Optional<SalesOrderEntity> findByIdAndCompanyId(UUID id, UUID companyId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT o FROM SalesOrderEntity o WHERE o.id = :id AND o.companyId = :companyId")
    Optional<SalesOrderEntity> findByIdAndCompanyIdForUpdate(
            @Param("id") UUID id,
            @Param("companyId") UUID companyId
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT o FROM SalesOrderEntity o WHERE o.companyId = :companyId AND o.id IN :ids")
    List<SalesOrderEntity> findAllByCompanyIdAndIdInForUpdate(
            @Param("companyId") UUID companyId,
            @Param("ids") Collection<UUID> ids
    );
}

