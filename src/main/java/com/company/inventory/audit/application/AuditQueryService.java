package com.company.inventory.audit.application;

import com.company.inventory.common.api.PagedResponse;
import org.springframework.data.domain.Pageable;

import java.util.UUID;

/**
 * Public read-only query interface of the {@code audit} module.
 */
public interface AuditQueryService {

    PagedResponse<AuditEventView> listCompanyAuditEvents(
            UUID companyId,
            AuditEventFilterCriteria criteria,
            Pageable pageable
    );

    AuditEventView getCompanyAuditEvent(UUID companyId, UUID eventId);

    PagedResponse<AuditEventView> listPlatformAuditEvents(
            UUID companyIdFilter,
            AuditEventFilterCriteria criteria,
            Pageable pageable
    );
}

