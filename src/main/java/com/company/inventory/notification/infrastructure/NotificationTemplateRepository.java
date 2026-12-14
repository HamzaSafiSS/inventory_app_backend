package com.company.inventory.notification.infrastructure;

import com.company.inventory.notification.domain.NotificationTemplateEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

interface NotificationTemplateRepository extends JpaRepository<NotificationTemplateEntity, UUID> {

    List<NotificationTemplateEntity> findAllByActiveTrueOrderByNotificationTypeAscChannelAsc();

    @Query("""
            SELECT t FROM NotificationTemplateEntity t
            WHERE t.notificationType = :notificationType
              AND t.active = true
              AND (t.companyId = :companyId OR t.companyId IS NULL)
            ORDER BY CASE WHEN t.companyId IS NULL THEN 1 ELSE 0 END ASC, t.templateVersion DESC
            """)
    List<NotificationTemplateEntity> findActiveForCompany(
            @Param("companyId") UUID companyId,
            @Param("notificationType") String notificationType
    );
}
