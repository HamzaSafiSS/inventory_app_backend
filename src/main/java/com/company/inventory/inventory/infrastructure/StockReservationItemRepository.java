package com.company.inventory.inventory.infrastructure;

import com.company.inventory.inventory.domain.StockReservationItemEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

interface StockReservationItemRepository extends JpaRepository<StockReservationItemEntity, UUID> {

    List<StockReservationItemEntity> findAllByCompanyIdAndReservationIdOrderByCreatedAtAsc(
            UUID companyId,
            UUID reservationId
    );
}

