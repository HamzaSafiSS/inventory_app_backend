package com.company.inventory.common.application;

import java.util.Optional;
import java.util.UUID;

/**
 * Extension point allowing Phase 6 authentication to supply the authenticated actor UUID
 * to JPA auditing without coupling {@code common} to {@code identity} or {@code tenant}.
 */
@FunctionalInterface
public interface CurrentActorProvider {

    Optional<UUID> getCurrentActorId();
}

