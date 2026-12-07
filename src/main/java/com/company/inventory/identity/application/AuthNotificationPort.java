package com.company.inventory.identity.application;

import java.util.UUID;

/**
 * Outbound delivery abstraction for authentication tokens (password resets,
 * account activations, and employee invitations).
 * Implementations must never expose raw tokens in application logs or API responses.
 */
public interface AuthNotificationPort {

    void sendPasswordResetToken(String principalType, UUID principalId, String email, String rawToken);

    void sendAccountActivationToken(String principalType, UUID principalId, String email, String rawToken);

    void sendEmployeeInvitationToken(UUID companyId, UUID invitationId, String email, String rawToken);
}

