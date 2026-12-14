package com.company.inventory.notification.infrastructure;

import com.company.inventory.notification.domain.NotificationChannel;
import com.company.inventory.notification.domain.NotificationPreferenceEntity;
import com.company.inventory.notification.domain.NotificationRecipientType;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface NotificationPreferenceRepository extends JpaRepository<NotificationPreferenceEntity, UUID> {

    Optional<NotificationPreferenceEntity> findByCompanyIdAndRecipientTypeAndRecipientIdAndNotificationTypeAndChannel(
            UUID companyId,
            NotificationRecipientType recipientType,
            UUID recipientId,
            String notificationType,
            NotificationChannel channel
    );

    List<NotificationPreferenceEntity> findAllByCompanyIdAndRecipientTypeAndRecipientId(
            UUID companyId,
            NotificationRecipientType recipientType,
            UUID recipientId
    );

    List<NotificationPreferenceEntity> findAllByCompanyIdAndRecipientTypeAndRecipientIdIn(
            UUID companyId,
            NotificationRecipientType recipientType,
            Collection<UUID> recipientIds
    );
}
