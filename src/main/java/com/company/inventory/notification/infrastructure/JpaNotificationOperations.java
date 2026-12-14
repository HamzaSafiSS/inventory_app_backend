package com.company.inventory.notification.infrastructure;

import com.company.inventory.notification.application.NotificationOperations;
import com.company.inventory.notification.domain.NotificationChannel;
import com.company.inventory.notification.domain.NotificationDeliveryEntity;
import com.company.inventory.notification.domain.NotificationDeliveryStatus;
import com.company.inventory.notification.domain.NotificationEntity;
import com.company.inventory.notification.domain.NotificationPreferenceEntity;
import com.company.inventory.notification.domain.NotificationRecipientType;
import com.company.inventory.notification.domain.NotificationStatus;
import com.company.inventory.tenant.application.TenantContextPort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Persistence-backed notification lifecycle operations. In-app notifications are confirmed as
 * delivered immediately; email notifications remain pending until an asynchronous job records the
 * provider outcome.
 */
@Service
class JpaNotificationOperations implements NotificationOperations {

    private static final Logger log = LoggerFactory.getLogger(JpaNotificationOperations.class);

    private final NotificationRepository notificationRepository;
    private final NotificationPreferenceRepository preferenceRepository;
    private final NotificationDeliveryRepository deliveryRepository;
    private final TenantContextPort tenantContextPort;

    JpaNotificationOperations(
            NotificationRepository notificationRepository,
            NotificationPreferenceRepository preferenceRepository,
            NotificationDeliveryRepository deliveryRepository,
            TenantContextPort tenantContextPort
    ) {
        this.notificationRepository = notificationRepository;
        this.preferenceRepository = preferenceRepository;
        this.deliveryRepository = deliveryRepository;
        this.tenantContextPort = tenantContextPort;
    }

    @Override
    @Transactional
    public UUID create(CreateNotificationCommand command) {
        tenantContextPort.applyTransactionTenantContext(command.companyId());
        Optional<NotificationEntity> existing = notificationRepository
                .findByCompanyIdAndDeduplicationKey(command.companyId(), command.deduplicationKey());
        if (existing.isPresent()) {
            return existing.get().getId();
        }
        NotificationEntity notification = new NotificationEntity(
                command.companyId(),
                command.recipientType(),
                command.recipientId(),
                command.recipientMembershipId(),
                command.recipientAddress(),
                command.channel(),
                command.notificationType(),
                command.templateCode(),
                command.subject(),
                command.body(),
                command.sourceEventId(),
                command.deduplicationKey(),
                command.relatedEntityType(),
                command.relatedEntityId()
        );
        Instant now = Instant.now();
        notificationRepository.save(notification);
        if (command.channel() == NotificationChannel.IN_APP) {
            notification.markDelivered(now);
            deliveryRepository.save(new NotificationDeliveryEntity(
                    command.companyId(),
                    notification.getId(),
                    NotificationChannel.IN_APP,
                    1,
                    NotificationDeliveryStatus.SENT,
                    "IN_APP",
                    null,
                    now
            ));
        }
        log.debug("Created {} notification {} for {} {} (type {})",
                command.channel(), notification.getId(), command.recipientType(),
                command.recipientId(), command.notificationType());
        return notification.getId();
    }

    @Override
    @Transactional(readOnly = true)
    public boolean exists(UUID companyId, String deduplicationKey) {
        tenantContextPort.applyTransactionTenantContext(companyId);
        return notificationRepository.existsByCompanyIdAndDeduplicationKey(companyId, deduplicationKey);
    }

    @Override
    @Transactional(readOnly = true)
    public boolean isEnabled(
            UUID companyId,
            NotificationRecipientType recipientType,
            UUID recipientId,
            String notificationType,
            NotificationChannel channel,
            boolean mandatory
    ) {
        if (mandatory) {
            return true;
        }
        tenantContextPort.applyTransactionTenantContext(companyId);
        return preferenceRepository
                .findByCompanyIdAndRecipientTypeAndRecipientIdAndNotificationTypeAndChannel(
                        companyId, recipientType, recipientId, notificationType, channel)
                .map(NotificationPreferenceEntity::isEnabled)
                .orElse(true);
    }

    @Override
    @Transactional
    public void markProcessing(UUID companyId, UUID notificationId) {
        tenantContextPort.applyTransactionTenantContext(companyId);
        NotificationEntity notification = require(companyId, notificationId);
        notification.markProcessing();
        notificationRepository.save(notification);
    }

    @Override
    @Transactional
    public void markSent(UUID companyId, UUID notificationId, String providerReference) {
        tenantContextPort.applyTransactionTenantContext(companyId);
        NotificationEntity notification = require(companyId, notificationId);
        Instant now = Instant.now();
        notification.markSent(now);
        notificationRepository.save(notification);
        int attempt = nextAttempt(companyId, notificationId);
        deliveryRepository.save(new NotificationDeliveryEntity(
                companyId,
                notificationId,
                notification.getChannel(),
                attempt,
                NotificationDeliveryStatus.SENT,
                providerReference,
                null,
                now
        ));
    }

    @Override
    @Transactional
    public void recordAttemptFailure(UUID companyId, UUID notificationId, String safeError, boolean exhausted) {
        tenantContextPort.applyTransactionTenantContext(companyId);
        NotificationEntity notification = require(companyId, notificationId);
        int attempt = nextAttempt(companyId, notificationId);
        Instant now = Instant.now();
        deliveryRepository.save(new NotificationDeliveryEntity(
                companyId,
                notificationId,
                notification.getChannel(),
                attempt,
                NotificationDeliveryStatus.FAILED,
                null,
                truncate(safeError),
                now
        ));
        if (exhausted) {
            notification.markFailed(now);
            notificationRepository.save(notification);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<NotificationSnapshot> find(UUID companyId, UUID notificationId) {
        tenantContextPort.applyTransactionTenantContext(companyId);
        return notificationRepository.findByIdAndCompanyId(notificationId, companyId)
                .map(notification -> new NotificationSnapshot(
                        notification.getId(),
                        notification.getCompanyId(),
                        notification.getChannel(),
                        notification.getRecipientType(),
                        notification.getRecipientId(),
                        notification.getRecipientAddress(),
                        notification.getSubject(),
                        notification.getBody(),
                        notification.getStatus()
                ));
    }

    @Override
    @Transactional(readOnly = true)
    public Map<UUID, Long> countRecentDeliveryFailuresByCompany(Instant since) {
        tenantContextPort.applyTransactionRlsScope("PLATFORM_ADMIN");
        Map<UUID, Long> counts = new LinkedHashMap<>();
        for (Object[] row : deliveryRepository.countRecentFailuresByCompany(since)) {
            if (row[0] instanceof UUID companyId && row[1] instanceof Number count) {
                counts.put(companyId, count.longValue());
            }
        }
        return Map.copyOf(counts);
    }

    private NotificationEntity require(UUID companyId, UUID notificationId) {
        return notificationRepository.findByIdAndCompanyId(notificationId, companyId)
                .orElseThrow(() -> new IllegalStateException(
                        "Notification " + notificationId + " not found in company " + companyId));
    }

    private int nextAttempt(UUID companyId, UUID notificationId) {
        long existing = deliveryRepository.countByCompanyIdAndNotificationId(companyId, notificationId);
        return (int) existing + 1;
    }

    private static String truncate(String value) {
        if (value == null) {
            return null;
        }
        return value.length() <= 1000 ? value : value.substring(0, 1000);
    }

    static NotificationStatus statusOf(NotificationEntity notification) {
        return notification.getStatus();
    }
}
