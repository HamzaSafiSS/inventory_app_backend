package com.company.inventory.notification.infrastructure;

import com.company.inventory.notification.domain.NotificationChannel;
import com.company.inventory.notification.domain.NotificationEntity;
import com.company.inventory.notification.domain.NotificationRecipientType;
import com.company.inventory.notification.domain.NotificationStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface NotificationRepository
        extends JpaRepository<NotificationEntity, UUID>, JpaSpecificationExecutor<NotificationEntity> {

    Optional<NotificationEntity> findByIdAndCompanyId(UUID id, UUID companyId);

    Optional<NotificationEntity> findByCompanyIdAndDeduplicationKey(UUID companyId, String deduplicationKey);

    boolean existsByCompanyIdAndDeduplicationKey(UUID companyId, String deduplicationKey);

    Page<NotificationEntity> findAllByCompanyIdAndRecipientTypeAndRecipientId(
            UUID companyId,
            NotificationRecipientType recipientType,
            UUID recipientId,
            Pageable pageable
    );

    Page<NotificationEntity> findAllByCompanyIdAndRecipientTypeAndRecipientIdIn(
            UUID companyId,
            NotificationRecipientType recipientType,
            Collection<UUID> recipientIds,
            Pageable pageable
    );

    @Modifying(clearAutomatically = true)
    @Query("""
            UPDATE NotificationEntity n
            SET n.status = com.company.inventory.notification.domain.NotificationStatus.READ,
                n.readAt = :now
            WHERE n.companyId = :companyId
              AND n.recipientType = :recipientType
              AND n.recipientId = :recipientId
              AND n.status <> com.company.inventory.notification.domain.NotificationStatus.READ
              AND n.status <> com.company.inventory.notification.domain.NotificationStatus.CANCELLED
            """)
    int markAllRead(
            @Param("companyId") UUID companyId,
            @Param("recipientType") NotificationRecipientType recipientType,
            @Param("recipientId") UUID recipientId,
            @Param("now") Instant now
    );

    List<NotificationEntity> findAllByCompanyIdAndRecipientTypeAndRecipientIdInAndStatusNot(
            UUID companyId,
            NotificationRecipientType recipientType,
            Collection<UUID> recipientIds,
            NotificationStatus status
    );

    long countByCompanyIdAndChannel(UUID companyId, NotificationChannel channel);

    long countByCompanyIdAndStatus(UUID companyId, NotificationStatus status);
}
