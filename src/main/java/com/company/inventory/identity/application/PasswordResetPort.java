package com.company.inventory.identity.application;

import java.util.UUID;

public interface PasswordResetPort {

    /**
     * Generates a fresh time-limited password reset token, revoking prior unused tokens
     * for the same principal, and returns the raw one-time token for delivery.
     */
    String createResetToken(String principalType, UUID principalId, String requestedIp);

    /**
     * Validates and consumes the reset token atomically, returning the owning principal ID.
     */
    UUID consumeResetToken(String principalType, String rawToken);
}

