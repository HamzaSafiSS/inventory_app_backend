package com.company.inventory.identity.infrastructure;

import com.company.inventory.audit.application.AuditEventPublisher;
import com.company.inventory.audit.application.AuditEventRequest;
import com.company.inventory.common.config.SecurityProperties;
import com.company.inventory.common.exception.BadRequestException;
import com.company.inventory.common.exception.ResourceNotFoundException;
import com.company.inventory.common.exception.UnauthorizedException;
import com.company.inventory.identity.application.TokenSessionPort;
import com.company.inventory.identity.domain.PrincipalType;
import com.company.inventory.identity.domain.RefreshSessionEntity;
import com.company.inventory.identity.domain.RefreshSessionStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.stream.Collectors;

@Service
class JpaTokenSessionService implements TokenSessionPort {

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final Base64.Encoder BASE64_URL = Base64.getUrlEncoder().withoutPadding();

    private final RefreshSessionRepository refreshSessionRepository;
    private final JwtTokenService jwtTokenService;
    private final SecurityProperties securityProperties;
    private final SecurityStateMutationHelper mutationHelper;
    private final AuditEventPublisher auditEventPublisher;

    JpaTokenSessionService(
            RefreshSessionRepository refreshSessionRepository,
            JwtTokenService jwtTokenService,
            SecurityProperties securityProperties,
            SecurityStateMutationHelper mutationHelper,
            AuditEventPublisher auditEventPublisher
    ) {
        this.refreshSessionRepository = refreshSessionRepository;
        this.jwtTokenService = jwtTokenService;
        this.securityProperties = securityProperties;
        this.mutationHelper = mutationHelper;
        this.auditEventPublisher = auditEventPublisher;
    }

    @Override
    @Transactional
    public IssuedSessionTokens issueNewSession(
            String principalType,
            UUID principalId,
            String email,
            String fullName,
            UUID activeCompanyId,
            String ipAddress,
            String userAgent
    ) {
        PrincipalType parsedType = parsePrincipalType(principalType);
        Instant now = Instant.now();
        String rawRefreshToken = generateOpaqueToken();
        String tokenHash = sha256Hex(rawRefreshToken);
        long refreshTtl = securityProperties.jwt().refreshTokenTtlSeconds();
        long accessTtl = securityProperties.jwt().accessTokenTtlSeconds();

        RefreshSessionEntity session = new RefreshSessionEntity(
                parsedType,
                principalId,
                UUID.randomUUID(),
                null,
                tokenHash,
                activeCompanyId,
                now.plusSeconds(refreshTtl),
                ipAddress,
                userAgent,
                now
        );
        RefreshSessionEntity saved = refreshSessionRepository.save(session);
        String accessToken = jwtTokenService.generateAccessToken(
                parsedType.name(),
                principalId,
                email,
                fullName,
                saved.getId(),
                activeCompanyId,
                now
        );
        return new IssuedSessionTokens(saved.getId(), accessToken, accessTtl, rawRefreshToken, refreshTtl);
    }

    @Override
    @Transactional
    public RotatedSessionTokens rotateRefreshSession(
            Set<String> allowedPrincipalTypes,
            String rawRefreshToken,
            String ipAddress,
            String userAgent,
            BiConsumer<UUID, UUID> activePrincipalAndCompanyValidator
    ) {
        if (rawRefreshToken == null || rawRefreshToken.isBlank()) {
            throw new UnauthorizedException("MISSING_REFRESH_TOKEN", "Refresh token cookie is required");
        }
        Set<PrincipalType> allowedTypes = allowedPrincipalTypes.stream()
                .map(this::parsePrincipalType)
                .collect(Collectors.toSet());
        String tokenHash = sha256Hex(rawRefreshToken);
        Instant now = Instant.now();

        RefreshSessionEntity existing = refreshSessionRepository.findByTokenHashForUpdate(tokenHash)
                .orElseThrow(() -> new UnauthorizedException("INVALID_REFRESH_TOKEN", "Refresh token is invalid"));

        if (!allowedTypes.contains(existing.getPrincipalType())) {
            throw new UnauthorizedException("INVALID_REFRESH_TOKEN", "Refresh token is invalid for this authentication channel");
        }

        if (existing.getStatus() == RefreshSessionStatus.ROTATED
                || (existing.getStatus() == RefreshSessionStatus.REVOKED
                && "TOKEN_REUSE_DETECTED".equals(existing.getRevocationReason()))) {
            mutationHelper.revokeCompromisedFamilyAndAudit(
                    existing.getFamilyId(),
                    existing.getPrincipalType(),
                    existing.getPrincipalId(),
                    existing.getId(),
                    ipAddress
            );
            throw new UnauthorizedException(
                    "REFRESH_TOKEN_REUSED",
                    "Refresh token reuse detected; session family has been revoked"
            );
        }

        if (existing.getStatus() == RefreshSessionStatus.REVOKED) {
            throw new UnauthorizedException("REFRESH_TOKEN_REVOKED", "Refresh session has been revoked");
        }

        if (existing.getStatus() == RefreshSessionStatus.EXPIRED || !existing.getExpiresAt().isAfter(now)) {
            existing.markExpired();
            refreshSessionRepository.save(existing);
            throw new UnauthorizedException("REFRESH_TOKEN_EXPIRED", "Refresh session has expired");
        }

        // Validate that the underlying account & optional active company membership remain valid
        activePrincipalAndCompanyValidator.accept(existing.getPrincipalId(), existing.getActiveCompanyId());

        String nextRawToken = generateOpaqueToken();
        String nextHash = sha256Hex(nextRawToken);
        long refreshTtl = securityProperties.jwt().refreshTokenTtlSeconds();
        long accessTtl = securityProperties.jwt().accessTokenTtlSeconds();

        RefreshSessionEntity nextSession = new RefreshSessionEntity(
                existing.getPrincipalType(),
                existing.getPrincipalId(),
                existing.getFamilyId(),
                existing.getId(),
                nextHash,
                existing.getActiveCompanyId(),
                now.plusSeconds(refreshTtl),
                ipAddress,
                userAgent,
                now
        );
        RefreshSessionEntity savedNext = refreshSessionRepository.save(nextSession);
        existing.markRotated(savedNext.getId(), now);
        refreshSessionRepository.save(existing);

        return new RotatedSessionTokens(
                savedNext.getId(),
                savedNext.getPrincipalId(),
                savedNext.getPrincipalType().name(),
                savedNext.getActiveCompanyId(),
                null, // Filled by caller once user/customer email & fullName are fetched
                accessTtl,
                nextRawToken,
                refreshTtl
        );
    }

    @Override
    public String issueAccessToken(
            String principalType,
            UUID principalId,
            String email,
            String fullName,
            UUID sessionId,
            UUID activeCompanyId
    ) {
        return jwtTokenService.generateAccessToken(
                principalType,
                principalId,
                email,
                fullName,
                sessionId,
                activeCompanyId,
                Instant.now()
        );
    }

    @Override
    @Transactional
    public void updateSessionActiveCompany(UUID sessionId, UUID principalId, UUID companyId) {
        refreshSessionRepository.findById(sessionId).ifPresent(session -> {
            if (session.getPrincipalId().equals(principalId) && session.getStatus() == RefreshSessionStatus.ACTIVE) {
                session.updateActiveCompanyId(companyId);
                refreshSessionRepository.save(session);
            }
        });
    }

    @Override
    @Transactional
    public void revokeByRawRefreshToken(Set<String> allowedPrincipalTypes, String rawRefreshToken, String reason) {
        if (rawRefreshToken == null || rawRefreshToken.isBlank()) {
            return;
        }
        Set<PrincipalType> allowedTypes = allowedPrincipalTypes.stream()
                .map(this::parsePrincipalType)
                .collect(Collectors.toSet());
        String tokenHash = sha256Hex(rawRefreshToken);
        refreshSessionRepository.findByTokenHashForUpdate(tokenHash).ifPresent(session -> {
            if (allowedTypes.contains(session.getPrincipalType()) && session.getStatus() == RefreshSessionStatus.ACTIVE) {
                session.revoke(reason, Instant.now());
                refreshSessionRepository.save(session);
            }
        });
    }

    @Override
    @Transactional
    public void revokeAllForPrincipal(String principalType, UUID principalId, String reason) {
        PrincipalType parsedType = parsePrincipalType(principalType);
        Instant now = Instant.now();
        List<RefreshSessionEntity> sessions = refreshSessionRepository
                .findAllByPrincipalTypeAndPrincipalIdAndStatus(parsedType, principalId, RefreshSessionStatus.ACTIVE);
        for (RefreshSessionEntity session : sessions) {
            session.revoke(reason, now);
        }
        refreshSessionRepository.saveAll(sessions);
    }

    @Override
    @Transactional
    public void revokeSessionById(String principalType, UUID principalId, UUID sessionId, String reason, String ipAddress) {
        PrincipalType parsedType = parsePrincipalType(principalType);
        RefreshSessionEntity session = refreshSessionRepository
                .findByIdAndPrincipalTypeAndPrincipalId(sessionId, parsedType, principalId)
                .orElseThrow(() -> new ResourceNotFoundException("RefreshSession", sessionId));
        if (session.getStatus() == RefreshSessionStatus.ACTIVE) {
            session.revoke(reason, Instant.now());
            refreshSessionRepository.save(session);
            auditEventPublisher.record(AuditEventRequest.success(
                    session.getActiveCompanyId(),
                    principalId,
                    parsedType.name(),
                    "AUTH_SESSION_REVOKED",
                    "RefreshSession",
                    sessionId,
                    null,
                    null,
                    ipAddress
            ));
        }
    }

    @Override
    @Transactional(readOnly = true)
    public List<SessionView> listActiveSessions(String principalType, UUID principalId, UUID currentSessionId) {
        PrincipalType parsedType = parsePrincipalType(principalType);
        Instant now = Instant.now();
        return refreshSessionRepository
                .findAllByPrincipalTypeAndPrincipalIdAndStatusAndExpiresAtAfterOrderByCreatedAtDesc(
                        parsedType, principalId, RefreshSessionStatus.ACTIVE, now
                )
                .stream()
                .map(s -> new SessionView(
                        s.getId(),
                        s.getActiveCompanyId(),
                        s.getIpAddress(),
                        s.getUserAgent(),
                        s.getCreatedAt(),
                        s.getLastUsedAt(),
                        s.getExpiresAt(),
                        s.getId().equals(currentSessionId)
                ))
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public boolean isSessionActive(UUID sessionId, UUID principalId) {
        if (sessionId == null || principalId == null) {
            return false;
        }
        Instant now = Instant.now();
        return refreshSessionRepository.findById(sessionId)
                .filter(s -> s.getPrincipalId().equals(principalId))
                .filter(s -> s.getStatus() == RefreshSessionStatus.ACTIVE)
                .filter(s -> s.getExpiresAt().isAfter(now))
                .isPresent();
    }

    @Override
    public String generateOpaqueToken() {
        byte[] bytes = new byte[32];
        SECURE_RANDOM.nextBytes(bytes);
        return BASE64_URL.encodeToString(bytes);
    }

    @Override
    public String sha256Hex(String rawToken) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hashed = digest.digest(rawToken.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hashed);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    private PrincipalType parsePrincipalType(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new BadRequestException("INVALID_PRINCIPAL_TYPE", "Principal type is required");
        }
        try {
            return PrincipalType.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException("INVALID_PRINCIPAL_TYPE", "Unsupported principal type: " + raw);
        }
    }
}
