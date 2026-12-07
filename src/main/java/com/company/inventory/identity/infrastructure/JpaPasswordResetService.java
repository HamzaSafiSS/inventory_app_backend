package com.company.inventory.identity.infrastructure;

import com.company.inventory.common.config.SecurityProperties;
import com.company.inventory.common.exception.BadRequestException;
import com.company.inventory.identity.application.PasswordResetPort;
import com.company.inventory.identity.application.TokenSessionPort;
import com.company.inventory.identity.domain.PasswordResetTokenEntity;
import com.company.inventory.identity.domain.PrincipalType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

@Service
class JpaPasswordResetService implements PasswordResetPort {

    private final PasswordResetTokenRepository repository;
    private final TokenSessionPort tokenSessionPort;
    private final SecurityProperties securityProperties;

    JpaPasswordResetService(
            PasswordResetTokenRepository repository,
            TokenSessionPort tokenSessionPort,
            SecurityProperties securityProperties
    ) {
        this.repository = repository;
        this.tokenSessionPort = tokenSessionPort;
        this.securityProperties = securityProperties;
    }

    @Override
    @Transactional
    public String createResetToken(String principalType, UUID principalId, String requestedIp) {
        PrincipalType parsedType = PrincipalType.valueOf(principalType.trim().toUpperCase(Locale.ROOT));
        Instant now = Instant.now();

        List<PasswordResetTokenEntity> activeExisting = repository
                .findAllByPrincipalTypeAndPrincipalIdAndUsedAtIsNullAndRevokedAtIsNull(parsedType, principalId);
        for (PasswordResetTokenEntity old : activeExisting) {
            old.revoke(now);
        }
        repository.saveAll(activeExisting);

        String rawToken = tokenSessionPort.generateOpaqueToken();
        String hash = tokenSessionPort.sha256Hex(rawToken);
        Instant expiresAt = now.plus(securityProperties.tokenTtl().passwordResetMinutes(), ChronoUnit.MINUTES);

        repository.save(new PasswordResetTokenEntity(parsedType, principalId, hash, expiresAt, requestedIp));
        return rawToken;
    }

    @Override
    @Transactional
    public UUID consumeResetToken(String principalType, String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            throw new BadRequestException("INVALID_RESET_TOKEN", "Password reset token is invalid or expired");
        }
        PrincipalType parsedType = PrincipalType.valueOf(principalType.trim().toUpperCase(Locale.ROOT));
        String hash = tokenSessionPort.sha256Hex(rawToken.trim());
        Instant now = Instant.now();

        PasswordResetTokenEntity token = repository.findForUpdate(hash, parsedType)
                .orElseThrow(() -> new BadRequestException(
                        "INVALID_RESET_TOKEN",
                        "Password reset token is invalid or expired"
                ));

        if (!token.isUsable(now)) {
            throw new BadRequestException("INVALID_RESET_TOKEN", "Password reset token is invalid or expired");
        }

        token.markUsed(now);
        repository.save(token);
        return token.getPrincipalId();
    }
}

