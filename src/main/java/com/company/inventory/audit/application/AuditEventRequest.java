package com.company.inventory.audit.application;

import java.util.Map;
import java.util.UUID;

/**
 * Command payload for recording an immutable audit event.
 */
public record AuditEventRequest(
        UUID companyId,
        UUID actorUserId,
        String actorType,
        String action,
        String entityType,
        UUID entityId,
        Map<String, Object> oldValues,
        Map<String, Object> newValues,
        String ipAddress,
        String outcome,
        String reason
) {
    public static AuditEventRequest success(
            UUID companyId,
            UUID actorUserId,
            String actorType,
            String action,
            String entityType,
            UUID entityId,
            Map<String, Object> oldValues,
            Map<String, Object> newValues,
            String ipAddress
    ) {
        return new AuditEventRequest(
                companyId,
                actorUserId,
                actorType,
                action,
                entityType,
                entityId,
                oldValues,
                newValues,
                ipAddress,
                "SUCCESS",
                null
        );
    }

    public static AuditEventRequest denied(
            UUID companyId,
            UUID actorUserId,
            String actorType,
            String action,
            String entityType,
            UUID entityId,
            String ipAddress,
            String reason
    ) {
        return new AuditEventRequest(
                companyId,
                actorUserId,
                actorType,
                action,
                entityType,
                entityId,
                null,
                null,
                ipAddress,
                "DENIED",
                reason
        );
    }

    public static AuditEventRequest failure(
            UUID companyId,
            UUID actorUserId,
            String actorType,
            String action,
            String entityType,
            UUID entityId,
            String ipAddress,
            String reason
    ) {
        return new AuditEventRequest(
                companyId,
                actorUserId,
                actorType,
                action,
                entityType,
                entityId,
                null,
                null,
                ipAddress,
                "FAILURE",
                reason
        );
    }
}

