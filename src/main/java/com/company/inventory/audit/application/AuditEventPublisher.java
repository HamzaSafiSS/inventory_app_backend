package com.company.inventory.audit.application;

import java.util.UUID;

/**
 * Public application interface of the {@code audit} module for recording immutable
 * security and business events.
 */
public interface AuditEventPublisher {

    /**
     * Records an audit event in the current transaction (or creates one if none is active).
     */
    UUID record(AuditEventRequest request);

    /**
     * Records a security-sensitive failure/denial event in an independent transaction
     * ({@code REQUIRES_NEW}) so security audit trails persist even when the caller transaction rolls back.
     */
    UUID recordImmediate(AuditEventRequest request);
}

