package com.company.inventory.identity.infrastructure;

import com.company.inventory.audit.application.AuditEventPublisher;
import com.company.inventory.audit.application.AuditEventRequest;
import com.company.inventory.identity.domain.PrincipalType;
import com.company.inventory.identity.domain.RefreshSessionEntity;
import com.company.inventory.identity.domain.RefreshSessionStatus;
import com.company.inventory.identity.domain.UserEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Commits security-critical state changes (refresh token family revocation on reuse detection
 * and failed login attempt lockout counters) in independent {@code REQUIRES_NEW} transactions
 * so throwing 401/429 exceptions never rolls back security protections.
 */
@Service
class SecurityStateMutationHelper {

    private final RefreshSessionRepository refreshSessionRepository;
    private final UserRepository userRepository;
    private final AuditEventPublisher auditEventPublisher;

    SecurityStateMutationHelper(
            RefreshSessionRepository refreshSessionRepository,
            UserRepository userRepository,
            AuditEventPublisher auditEventPublisher
    ) {
        this.refreshSessionRepository = refreshSessionRepository;
        this.userRepository = userRepository;
        this.auditEventPublisher = auditEventPublisher;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    void revokeCompromisedFamilyAndAudit(
            UUID familyId,
            PrincipalType principalType,
            UUID principalId,
            UUID sessionId,
            String ipAddress
    ) {
        Instant now = Instant.now();
        List<RefreshSessionEntity> activeFamilySessions =
                refreshSessionRepository.findAllByFamilyIdAndStatus(familyId, RefreshSessionStatus.ACTIVE);
        for (RefreshSessionEntity s : activeFamilySessions) {
            s.revoke("TOKEN_REUSE_DETECTED", now);
        }
        refreshSessionRepository.saveAll(activeFamilySessions);

        auditEventPublisher.recordImmediate(AuditEventRequest.denied(
                null,
                principalId,
                principalType.name(),
                "AUTH_REFRESH_TOKEN_REUSE_DETECTED",
                "RefreshSession",
                sessionId,
                ipAddress,
                "Replayed rotated or reuse-revoked refresh token; entire session family revoked"
        ));
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    boolean recordFailedInternalLoginAttempt(
            UUID userId,
            int maxAttempts,
            long lockoutMinutes,
            String ipAddress
    ) {
        UserEntity user = userRepository.findById(userId).orElse(null);
        if (user == null) {
            return false;
        }
        Instant now = Instant.now();
        int attempts = user.recordFailedLogin(now, maxAttempts, lockoutMinutes);
        userRepository.saveAndFlush(user);
        boolean lockedNow = user.isCurrentlyLocked(now);
        if (lockedNow) {
            auditEventPublisher.recordImmediate(AuditEventRequest.failure(
                    null,
                    userId,
                    "INTERNAL_USER",
                    "AUTH_ACCOUNT_LOCKED",
                    "User",
                    userId,
                    ipAddress,
                    "Account temporarily locked after " + attempts + " failed login attempts"
            ));
        }
        return lockedNow;
    }
}

