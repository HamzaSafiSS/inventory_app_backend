package com.company.inventory.notification.infrastructure;

import com.company.inventory.notification.domain.NotificationDeliveryEntity;
import com.company.inventory.notification.domain.NotificationDeliveryStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface NotificationDeliveryRepository extends JpaRepository<NotificationDeliveryEntity, UUID> {

    List<NotificationDeliveryEntity> findAllByCompanyIdAndNotificationIdOrderByAttemptNumberAsc(
            UUID companyId,
            UUID notificationId
    );

    long countByCompanyIdAndNotificationId(UUID companyId, UUID notificationId);

    long countByCompanyId(UUID companyId);

    long countByCompanyIdAndStatusAndAttemptedAtAfter(
            UUID companyId,
            NotificationDeliveryStatus status,
            Instant since
    );

    @Query("""
            SELECT d.companyId, COUNT(d)
            FROM NotificationDeliveryEntity d
            WHERE d.status = com.company.inventory.notification.domain.NotificationDeliveryStatus.FAILED
              AND d.attemptedAt >= :since
            GROUP BY d.companyId
            """)
    List<Object[]> countRecentFailuresByCompany(@Param("since") Instant since);

    Optional<NotificationDeliveryEntity> findTopByCompanyIdAndNotificationIdOrderByAttemptNumberDesc(
            UUID companyId,
            UUID notificationId
    );
}
