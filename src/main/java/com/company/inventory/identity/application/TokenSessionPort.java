package com.company.inventory.identity.application;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiConsumer;

public interface TokenSessionPort {

    IssuedSessionTokens issueNewSession(
            String principalType,
            UUID principalId,
            String email,
            String fullName,
            UUID activeCompanyId,
            String ipAddress,
            String userAgent
    );

    RotatedSessionTokens rotateRefreshSession(
            Set<String> allowedPrincipalTypes,
            String rawRefreshToken,
            String ipAddress,
            String userAgent,
            BiConsumer<UUID, UUID> activePrincipalAndCompanyValidator
    );

    String issueAccessToken(
            String principalType,
            UUID principalId,
            String email,
            String fullName,
            UUID sessionId,
            UUID activeCompanyId
    );

    void updateSessionActiveCompany(UUID sessionId, UUID principalId, UUID companyId);

    void revokeByRawRefreshToken(Set<String> allowedPrincipalTypes, String rawRefreshToken, String reason);

    void revokeAllForPrincipal(String principalType, UUID principalId, String reason);

    void revokeSessionById(String principalType, UUID principalId, UUID sessionId, String reason, String ipAddress);

    List<SessionView> listActiveSessions(String principalType, UUID principalId, UUID currentSessionId);

    boolean isSessionActive(UUID sessionId, UUID principalId);

    String generateOpaqueToken();

    String sha256Hex(String rawToken);

    record IssuedSessionTokens(
            UUID sessionId,
            String accessToken,
            long accessTokenExpiresInSeconds,
            String rawRefreshToken,
            long refreshTokenExpiresInSeconds
    ) {
    }

    record RotatedSessionTokens(
            UUID newSessionId,
            UUID principalId,
            String principalType,
            UUID activeCompanyId,
            String accessToken,
            long accessTokenExpiresInSeconds,
            String rawRefreshToken,
            long refreshTokenExpiresInSeconds
    ) {
    }

    record SessionView(
            UUID sessionId,
            UUID activeCompanyId,
            String ipAddress,
            String userAgent,
            Instant createdAt,
            Instant lastUsedAt,
            Instant expiresAt,
            boolean current
    ) {
    }
}
