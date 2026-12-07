package com.company.inventory.identity.infrastructure;

import com.company.inventory.common.config.SecurityProperties;
import com.company.inventory.common.exception.BadRequestException;
import com.company.inventory.identity.application.AccountActivationPort;
import com.company.inventory.identity.application.TokenSessionPort;
import com.company.inventory.identity.domain.AccountActivationTokenEntity;
import com.company.inventory.identity.domain.PrincipalType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

@Service
class JpaAccountActivationService implements AccountActivationPort {

    private final AccountActivationTokenRepository repository;
    private final TokenSessionPort tokenSessionPort;
    private final SecurityProperties securityProperties;

    JpaAccountActivationService(
            AccountActivationTokenRepository repository,
            TokenSessionPort tokenSessionPort,
            SecurityProperties securityProperties
    ) {
        this.repository = repository;
        this.tokenSessionPort = tokenSessionPort;
        this.securityProperties = securityProperties;
    }

    @Override
    @Transactional
    public String createActivationToken(String principalType, UUID principalId) {
        PrincipalType parsedType = PrincipalType.valueOf(principalType.trim().toUpperCase(Locale.ROOT));
        Instant now = Instant.now();

        List<AccountActivationTokenEntity> existing = repository
                .findAllByPrincipalTypeAndPrincipalIdAndUsedAtIsNullAndRevokedAtIsNull(parsedType, principalId);
        for (AccountActivationTokenEntity old : existing) {
            old.revoke(now);
        }
        repository.saveAll(existing);

        String rawToken = tokenSessionPort.generateOpaqueToken();
        String hash = tokenSessionPort.sha256Hex(rawToken);
        Instant expiresAt = now.plus(securityProperties.tokenTtl().accountActivationMinutes(), ChronoUnit.MINUTES);

        repository.save(new AccountActivationTokenEntity(parsedType, principalId, hash, expiresAt));
        return rawToken;
    }

    @Override
    @Transactional
    public UUID consumeActivationToken(String principalType, String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            throw new BadRequestException("INVALID_ACTIVATION_TOKEN", "Activation token is invalid or expired");
        }
        PrincipalType parsedType = PrincipalType.valueOf(principalType.trim().toUpperCase(Locale.ROOT));
        String hash = tokenSessionPort.sha256Hex(rawToken.trim());
        Instant now = Instant.now();

        AccountActivationTokenEntity token = repository.findForUpdate(hash, parsedType)
                .orElseThrow(() -> new BadRequestException(
                        "INVALID_ACTIVATION_TOKEN",
                        "Activation token is invalid or expired"
                ));

        if (!token.isUsable(now)) {
            throw new BadRequestException("INVALID_ACTIVATION_TOKEN", "Activation token is invalid or expired");
        }

        token.markUsed(now);
        repository.save(token);
        return token.getPrincipalId();
    }
}

