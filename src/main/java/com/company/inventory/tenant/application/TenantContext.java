package com.company.inventory.tenant.application;

import java.util.Objects;
import java.util.UUID;

/**
 * Immutable verified execution context populated by authentication/authorization
 * filters (Phase 6) or explicit system jobs.
 */
public record TenantContext(
        UUID companyId,
        UUID actorId,
        ActorType actorType,
        String correlationId
) {
    public TenantContext {
        Objects.requireNonNull(actorType, "actorType must not be null");
    }
}

