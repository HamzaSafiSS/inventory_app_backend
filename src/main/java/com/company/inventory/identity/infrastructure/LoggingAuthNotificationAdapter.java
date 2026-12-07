package com.company.inventory.identity.infrastructure;

import com.company.inventory.identity.application.AuthNotificationPort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.UUID;

/**
 * Default outbound auth token delivery adapter. Never logs raw tokens or credentials.
 */
@Service
class LoggingAuthNotificationAdapter implements AuthNotificationPort {

    private static final Logger log = LoggerFactory.getLogger(LoggingAuthNotificationAdapter.class);

    @Override
    public void sendPasswordResetToken(String principalType, UUID principalId, String email, String rawToken) {
        log.info("Queued password reset delivery for principalType={} principalId={}", principalType, principalId);
    }

    @Override
    public void sendAccountActivationToken(String principalType, UUID principalId, String email, String rawToken) {
        log.info("Queued account activation delivery for principalType={} principalId={}", principalType, principalId);
    }

    @Override
    public void sendEmployeeInvitationToken(UUID companyId, UUID invitationId, String email, String rawToken) {
        log.info("Queued employee invitation delivery for companyId={} invitationId={}", companyId, invitationId);
    }
}

