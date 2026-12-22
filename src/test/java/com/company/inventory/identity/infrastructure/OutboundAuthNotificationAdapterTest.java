package com.company.inventory.identity.infrastructure;

import com.company.inventory.common.application.EmailDeliveryException;
import com.company.inventory.common.application.OutboundEmailPort;
import com.company.inventory.common.config.EmailProperties;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OutboundAuthNotificationAdapterTest {

    private static EmailProperties properties() {
        return new EmailProperties(
                EmailProperties.EmailProvider.LOGGING,
                "no-reply@company.com",
                "Enterprise Inventory",
                null,
                "https://app.company.com/",
                new EmailProperties.BrevoProperties(
                        EmailProperties.BrevoTransport.API,
                        "https://api.brevo.com/v3",
                        "placeholder",
                        5000,
                        10000
                )
        );
    }

    @Test
    void buildsPortalAndInternalResetEmailsAndEmployeeInvitations() {
        OutboundEmailPort emailPort = mock(OutboundEmailPort.class);
        when(emailPort.sendEmail(any())).thenReturn("msg-1");
        OutboundAuthNotificationAdapter adapter = new OutboundAuthNotificationAdapter(emailPort, properties());

        UUID userId = UUID.randomUUID();
        UUID companyId = UUID.randomUUID();
        UUID invitationId = UUID.randomUUID();

        adapter.sendPasswordResetToken("CUSTOMER_PORTAL", userId, "customer@example.com", "tok+123");
        adapter.sendEmployeeInvitationToken(companyId, invitationId, "admin@example.com", "inv-456");

        ArgumentCaptor<OutboundEmailPort.OutboundEmailCommand> captor =
                ArgumentCaptor.forClass(OutboundEmailPort.OutboundEmailCommand.class);
        verify(emailPort, org.mockito.Mockito.times(2)).sendEmail(captor.capture());

        OutboundEmailPort.OutboundEmailCommand resetCmd = captor.getAllValues().get(0);
        assertThat(resetCmd.toEmail()).isEqualTo("customer@example.com");
        assertThat(resetCmd.textBody()).contains("https://app.company.com/portal/auth/reset-password?token=tok%2B123");
        assertThat(resetCmd.tags()).containsExactly("auth", "password-reset");

        OutboundEmailPort.OutboundEmailCommand inviteCmd = captor.getAllValues().get(1);
        assertThat(inviteCmd.toEmail()).isEqualTo("admin@example.com");
        assertThat(inviteCmd.textBody()).contains("https://app.company.com/auth/accept-invitation?token=inv-456");
        assertThat(inviteCmd.tags()).containsExactly("auth", "employee-invitation");
    }

    @Test
    void forgotPasswordSwallowsDeliveryFailureToAvoidAccountEnumeration() {
        OutboundEmailPort emailPort = mock(OutboundEmailPort.class);
        when(emailPort.sendEmail(any())).thenThrow(new EmailDeliveryException("Provider unavailable", true));
        OutboundAuthNotificationAdapter adapter = new OutboundAuthNotificationAdapter(emailPort, properties());

        assertThatCode(() -> adapter.sendPasswordResetToken(
                "INTERNAL_USER", UUID.randomUUID(), "user@company.com", "secret-token"
        )).doesNotThrowAnyException();
    }
}

