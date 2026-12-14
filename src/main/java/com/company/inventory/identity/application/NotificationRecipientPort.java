package com.company.inventory.identity.application;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Public application contract for resolving active internal notification recipients. The identity
 * module owns membership, role, and permission data; other modules never query those tables
 * directly.
 */
public interface NotificationRecipientPort {

    List<Recipient> findActiveRecipientsByPermission(UUID companyId, String permissionCode);

    Optional<Recipient> findActiveRecipientByMembership(UUID companyId, UUID membershipId);

    Optional<Recipient> findActiveRecipientByUserId(UUID companyId, UUID userId);

    record Recipient(
            UUID membershipId,
            UUID userId,
            String fullName,
            String email
    ) {
    }
}
