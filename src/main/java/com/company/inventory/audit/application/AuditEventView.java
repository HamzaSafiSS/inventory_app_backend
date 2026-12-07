package com.company.inventory.audit.application;

import java.time.Instant;
import java.util.UUID;

/**
 * Read-only projection of an {@code audit_events} record exposed via the REST API.
 */
public record AuditEventView(
        UUID id,
        UUID companyId,
        UUID actorUserId,
        String actorType,
        String action,
        String entityType,
        UUID entityId,
        String oldValues,
        String newValues,
        String ipAddress,
        String correlationId,
        String outcome,
        String reason,
        Instant occurredAt
) {
}

