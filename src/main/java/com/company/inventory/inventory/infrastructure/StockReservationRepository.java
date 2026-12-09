package com.company.inventory.inventory.infrastructure;

import com.company.inventory.inventory.domain.ReservationReferenceType;
import com.company.inventory.inventory.domain.ReservationStatus;
import com.company.inventory.inventory.domain.StockReservationEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface StockReservationRepository
        extends JpaRepository<StockReservationEntity, UUID>, JpaSpecificationExecutor<StockReservationEntity> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM StockReservationEntity r WHERE r.id = :id AND r.companyId = :companyId")
    Optional<StockReservationEntity> findByIdAndCompanyIdForUpdate(
            @Param("id") UUID id,
            @Param("companyId") UUID companyId
    );

    Optional<StockReservationEntity> findByIdAndCompanyId(UUID id, UUID companyId);

    boolean existsByCompanyIdAndReferenceTypeAndReservationReferenceAndStatusIn(
            UUID companyId,
            ReservationReferenceType referenceType,
            String reservationReference,
            Collection<ReservationStatus> statuses
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT r FROM StockReservationEntity r
            WHERE r.companyId = :companyId
              AND r.status IN :statuses
              AND r.expiresAt IS NOT NULL
              AND r.expiresAt <= :now
            ORDER BY r.expiresAt ASC
            """)
    List<StockReservationEntity> findExpiredForUpdate(
            @Param("companyId") UUID companyId,
            @Param("statuses") Collection<ReservationStatus> statuses,
            @Param("now") Instant now
    );
}

