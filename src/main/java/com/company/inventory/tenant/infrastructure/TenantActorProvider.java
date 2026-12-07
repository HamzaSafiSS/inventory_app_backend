package com.company.inventory.tenant.infrastructure;

import com.company.inventory.common.application.CurrentActorProvider;
import com.company.inventory.tenant.application.TenantContext;
import com.company.inventory.tenant.application.TenantContextHolder;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.UUID;

/**
 * Bridges {@link TenantContextHolder} to JPA auditing without coupling {@code common} to {@code tenant}.
 */
@Component
class TenantActorProvider implements CurrentActorProvider {

    @Override
    public Optional<UUID> getCurrentActorId() {
        return TenantContextHolder.get().map(TenantContext::actorId);
    }
}

