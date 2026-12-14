package com.company.inventory.background.application;

import java.util.UUID;

/**
 * Cross-module alert port used by background processing to notify authorized administrators when
 * asynchronous work exhausts its retry policy or an operational anomaly is detected. Safe error
 * text and summaries only; never raw payloads or PII.
 */
public interface SystemAlertPort {

    void alertJobFailure(UUID companyId, String jobType, UUID jobId, String safeErrorMessage);

    void alertOperationalCondition(
            UUID companyId,
            String alertType,
            String summary,
            String deduplicationKey
    );
}
