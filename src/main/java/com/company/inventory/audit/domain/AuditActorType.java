package com.company.inventory.audit.domain;

/**
 * Actor classification recorded on immutable audit events.
 */
public enum AuditActorType {
    INTERNAL_USER,
    SUPER_ADMIN,
    CUSTOMER_PORTAL,
    SYSTEM,
    ANONYMOUS
}

