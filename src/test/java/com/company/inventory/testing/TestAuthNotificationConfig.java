package com.company.inventory.testing;

import com.company.inventory.identity.application.AuthNotificationPort;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Test-only in-memory collector capturing outbound auth tokens delivered via {@link AuthNotificationPort}
 * so integration tests can verify recovery, activation, and invitation flows without exposing raw tokens
 * in production logs or API responses.
 */
@TestConfiguration(proxyBeanMethods = false)
public class TestAuthNotificationConfig {

    @Bean
    @Primary
    public TokenCaptureNotificationAdapter testAuthNotificationAdapter() {
        return new TokenCaptureNotificationAdapter();
    }

    public static class TokenCaptureNotificationAdapter implements AuthNotificationPort {

        private final Map<String, String> resetTokensByKey = new ConcurrentHashMap<>();
        private final Map<String, String> activationTokensByKey = new ConcurrentHashMap<>();
        private final Map<String, String> invitationTokensByKey = new ConcurrentHashMap<>();

        @Override
        public void sendPasswordResetToken(String principalType, UUID principalId, String email, String rawToken) {
            resetTokensByKey.put(principalType + ":" + email.toLowerCase(), rawToken);
        }

        @Override
        public void sendAccountActivationToken(String principalType, UUID principalId, String email, String rawToken) {
            activationTokensByKey.put(principalType + ":" + email.toLowerCase(), rawToken);
        }

        @Override
        public void sendEmployeeInvitationToken(UUID companyId, UUID invitationId, String email, String rawToken) {
            invitationTokensByKey.put(companyId + ":" + email.toLowerCase(), rawToken);
        }

        public String getResetToken(String principalType, String email) {
            return resetTokensByKey.get(principalType + ":" + email.toLowerCase());
        }

        public String getActivationToken(String principalType, String email) {
            return activationTokensByKey.get(principalType + ":" + email.toLowerCase());
        }

        public String getInvitationToken(UUID companyId, String email) {
            return invitationTokensByKey.get(companyId + ":" + email.toLowerCase());
        }
    }
}

