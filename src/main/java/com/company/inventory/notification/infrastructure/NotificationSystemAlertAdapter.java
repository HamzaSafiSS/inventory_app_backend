package com.company.inventory.notification.infrastructure;

import com.company.inventory.background.application.SystemAlertPort;
import com.company.inventory.identity.application.NotificationRecipientPort;
import com.company.inventory.notification.application.NotificationOperations;
import com.company.inventory.notification.application.NotificationOperations.CreateNotificationCommand;
import com.company.inventory.notification.domain.NotificationChannel;
import com.company.inventory.notification.domain.NotificationRecipientType;
import com.company.inventory.notification.domain.NotificationTemplateEntity;
import com.company.inventory.notification.domain.NotificationTemplateSelector;
import com.company.inventory.notification.domain.TemplateRenderException;
import com.company.inventory.notification.domain.TemplateRenderer;
import com.company.inventory.tenant.application.CompanyManagementPort;
import com.company.inventory.tenant.application.CompanyView;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Creates mandatory in-app alerts for administrators with {@code NOTIFICATION_MANAGE} when
 * asynchronous work exhausts its retry policy or an operational anomaly is detected.
 */
@Component
class NotificationSystemAlertAdapter implements SystemAlertPort {

    private static final Logger log = LoggerFactory.getLogger(NotificationSystemAlertAdapter.class);
    private static final String JOB_FAILURE_TYPE = "SYSTEM_JOB_FAILURE";
    private static final String OPERATIONAL_ALERT_TYPE = "SYSTEM_OPERATIONAL_ALERT";
    private static final String ADMIN_PERMISSION = "NOTIFICATION_MANAGE";

    private final NotificationOperations notificationOperations;
    private final NotificationTemplateRepository templateRepository;
    private final NotificationRecipientPort recipientPort;
    private final CompanyManagementPort companyManagementPort;

    NotificationSystemAlertAdapter(
            NotificationOperations notificationOperations,
            NotificationTemplateRepository templateRepository,
            NotificationRecipientPort recipientPort,
            CompanyManagementPort companyManagementPort
    ) {
        this.notificationOperations = notificationOperations;
        this.templateRepository = templateRepository;
        this.recipientPort = recipientPort;
        this.companyManagementPort = companyManagementPort;
    }

    @Override
    public void alertJobFailure(UUID companyId, String jobType, UUID jobId, String safeErrorMessage) {
        Map<String, Object> variables = new HashMap<>();
        variables.put("jobType", jobType);
        variables.put("jobId", jobId.toString());
        sendMandatoryAdminAlert(
                companyId,
                JOB_FAILURE_TYPE,
                variables,
                "SYSTEM_JOB_FAILURE:" + jobType + ":" + jobId,
                "BackgroundJob",
                jobId
        );
    }

    @Override
    public void alertOperationalCondition(
            UUID companyId,
            String alertType,
            String summary,
            String deduplicationKey
    ) {
        if (companyId == null) {
            log.warn("Operational alert [{}]: {}", alertType, summary);
            return;
        }
        Map<String, Object> variables = new HashMap<>();
        variables.put("alertType", alertType);
        variables.put("summary", summary);
        sendMandatoryAdminAlert(
                companyId,
                OPERATIONAL_ALERT_TYPE,
                variables,
                deduplicationKey,
                "OperationalAlert",
                null
        );
    }

    private void sendMandatoryAdminAlert(
            UUID companyId,
            String notificationType,
            Map<String, Object> baseVariables,
            String deduplicationPrefix,
            String relatedEntityType,
            UUID relatedEntityId
    ) {
        String language = companyManagementPort.findCompany(companyId)
                .map(CompanyView::defaultLanguage)
                .orElse("en");
        List<NotificationTemplateEntity> templates = NotificationTemplateSelector.selectByChannel(
                templateRepository.findActiveForCompany(companyId, notificationType),
                language
        );
        NotificationTemplateEntity template = templates.stream()
                .filter(candidate -> candidate.getChannel() == NotificationChannel.IN_APP)
                .findFirst()
                .orElse(null);
        if (template == null) {
            log.debug("No {} template configured for company {}", notificationType, companyId);
            return;
        }
        for (NotificationRecipientPort.Recipient recipient
                : recipientPort.findActiveRecipientsByPermission(companyId, ADMIN_PERMISSION)) {
            Map<String, Object> variables = new HashMap<>(baseVariables);
            variables.put("recipientName", recipient.fullName());
            String subject;
            String body;
            try {
                subject = TemplateRenderer.renderSubject(template, variables);
                body = TemplateRenderer.render(template, variables);
            } catch (TemplateRenderException ex) {
                log.warn("Unable to render {} alert: {}", notificationType, ex.getMessage());
                return;
            }
            notificationOperations.create(new CreateNotificationCommand(
                    companyId,
                    NotificationRecipientType.INTERNAL_USER,
                    recipient.userId(),
                    recipient.membershipId(),
                    recipient.email(),
                    NotificationChannel.IN_APP,
                    notificationType,
                    template.getTemplateCode(),
                    subject,
                    body,
                    null,
                    deduplicationPrefix + ":" + recipient.userId(),
                    relatedEntityType,
                    relatedEntityId
            ));
        }
    }
}
