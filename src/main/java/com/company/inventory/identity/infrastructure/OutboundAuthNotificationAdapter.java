package com.company.inventory.identity.infrastructure;

import com.company.inventory.common.application.EmailDeliveryException;
import com.company.inventory.common.application.OutboundEmailPort;
import com.company.inventory.common.config.EmailProperties;
import com.company.inventory.identity.application.AuthNotificationPort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.util.HtmlUtils;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

/**
 * Outbound authentication email adapter backed by {@link OutboundEmailPort}.
 * Never logs raw tokens, credentials, or recipient addresses.
 */
@Service
class OutboundAuthNotificationAdapter implements AuthNotificationPort {

    private static final Logger log = LoggerFactory.getLogger(OutboundAuthNotificationAdapter.class);
    private static final String CUSTOMER_PORTAL_TYPE = "CUSTOMER_PORTAL";

    private final OutboundEmailPort outboundEmailPort;
    private final EmailProperties emailProperties;

    OutboundAuthNotificationAdapter(OutboundEmailPort outboundEmailPort, EmailProperties emailProperties) {
        this.outboundEmailPort = outboundEmailPort;
        this.emailProperties = emailProperties;
    }

    @Override
    public void sendPasswordResetToken(String principalType, UUID principalId, String email, String rawToken) {
        String path = CUSTOMER_PORTAL_TYPE.equals(principalType)
                ? "/portal/auth/reset-password"
                : "/auth/reset-password";
        String actionUrl = buildActionUrl(path, rawToken);
        String subject = "Reset your password";
        String textBody = """
                A password reset was requested for your account.

                Open the reset page: %s

                Reset token: %s

                If you did not request this reset, you can safely ignore this email.
                """.formatted(actionUrl, rawToken);
        String htmlBody = """
                <div style="font-family:Arial,sans-serif;line-height:1.5;color:#111827;">
                  <p>A password reset was requested for your account.</p>
                  <p><a href="%s">Open Password Reset Page</a></p>
                  <p><strong>Reset token:</strong> <code>%s</code></p>
                  <p>If you did not request this reset, you can safely ignore this email.</p>
                </div>
                """.formatted(HtmlUtils.htmlEscape(actionUrl), HtmlUtils.htmlEscape(rawToken));

        try {
            outboundEmailPort.sendEmail(new OutboundEmailPort.OutboundEmailCommand(
                    email,
                    null,
                    subject,
                    htmlBody,
                    textBody,
                    List.of("auth", "password-reset")
            ));
            log.info("Dispatched password reset delivery for principalType={} principalId={}", principalType, principalId);
        } catch (EmailDeliveryException ex) {
            // Do not reveal account existence or provider failure details to forgot-password callers.
            log.error("Password reset delivery failed for principalType={} principalId={} reason={}",
                    principalType, principalId, ex.getMessage());
        }
    }

    @Override
    public void sendAccountActivationToken(String principalType, UUID principalId, String email, String rawToken) {
        String actionUrl = buildActionUrl("/auth/activate", rawToken);
        String subject = "Activate your Enterprise Inventory account";
        String textBody = """
                Your account has been created and requires activation.

                Open the activation page: %s

                Activation token: %s
                """.formatted(actionUrl, rawToken);
        String htmlBody = """
                <div style="font-family:Arial,sans-serif;line-height:1.5;color:#111827;">
                  <p>Your account has been created and requires activation.</p>
                  <p><a href="%s">Activate Account</a></p>
                  <p><strong>Activation token:</strong> <code>%s</code></p>
                </div>
                """.formatted(HtmlUtils.htmlEscape(actionUrl), HtmlUtils.htmlEscape(rawToken));

        outboundEmailPort.sendEmail(new OutboundEmailPort.OutboundEmailCommand(
                email,
                null,
                subject,
                htmlBody,
                textBody,
                List.of("auth", "account-activation")
        ));
        log.info("Dispatched account activation delivery for principalType={} principalId={}", principalType, principalId);
    }

    @Override
    public void sendEmployeeInvitationToken(UUID companyId, UUID invitationId, String email, String rawToken) {
        String actionUrl = buildActionUrl("/auth/accept-invitation", rawToken);
        String subject = "You are invited to join a company on Enterprise Inventory";
        String textBody = """
                You have been invited to join a company workspace on Enterprise Inventory.

                Open the invitation acceptance page: %s

                Invitation token: %s
                """.formatted(actionUrl, rawToken);
        String htmlBody = """
                <div style="font-family:Arial,sans-serif;line-height:1.5;color:#111827;">
                  <p>You have been invited to join a company workspace on Enterprise Inventory.</p>
                  <p><a href="%s">Accept Invitation</a></p>
                  <p><strong>Invitation token:</strong> <code>%s</code></p>
                </div>
                """.formatted(HtmlUtils.htmlEscape(actionUrl), HtmlUtils.htmlEscape(rawToken));

        outboundEmailPort.sendEmail(new OutboundEmailPort.OutboundEmailCommand(
                email,
                null,
                subject,
                htmlBody,
                textBody,
                List.of("auth", "employee-invitation")
        ));
        log.info("Dispatched employee invitation delivery for companyId={} invitationId={}", companyId, invitationId);
    }

    private String buildActionUrl(String path, String rawToken) {
        String baseUrl = emailProperties.frontendBaseUrl().replaceAll("/+$", "");
        String encodedToken = URLEncoder.encode(rawToken, StandardCharsets.UTF_8);
        return baseUrl + path + "?token=" + encodedToken;
    }
}

