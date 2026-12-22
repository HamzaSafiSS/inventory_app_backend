package com.company.inventory.notification.infrastructure;

import com.company.inventory.common.application.OutboundEmailPort;
import com.company.inventory.notification.application.EmailNotificationSender;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OutboundEmailNotificationSenderTest {

    @Test
    void delegatesNotificationEmailToOutboundEmailPortWithHtmlAndTextBodies() {
        OutboundEmailPort emailPort = mock(OutboundEmailPort.class);
        when(emailPort.sendEmail(any())).thenReturn("<brevo-msg-1>");

        OutboundEmailNotificationSender sender = new OutboundEmailNotificationSender(emailPort);
        String ref = sender.send(new EmailNotificationSender.EmailMessage(
                UUID.randomUUID(),
                UUID.randomUUID(),
                "buyer@example.com",
                "Order SO-100 confirmed",
                "Hello Buyer,\nYour order SO-100 is confirmed."
        ));

        assertThat(ref).isEqualTo("<brevo-msg-1>");
        ArgumentCaptor<OutboundEmailPort.OutboundEmailCommand> captor =
                ArgumentCaptor.forClass(OutboundEmailPort.OutboundEmailCommand.class);
        verify(emailPort).sendEmail(captor.capture());

        OutboundEmailPort.OutboundEmailCommand command = captor.getValue();
        assertThat(command.toEmail()).isEqualTo("buyer@example.com");
        assertThat(command.subject()).isEqualTo("Order SO-100 confirmed");
        assertThat(command.textBody()).isEqualTo("Hello Buyer,\nYour order SO-100 is confirmed.");
        assertThat(command.htmlBody()).contains("Hello Buyer,<br/>Your order SO-100 is confirmed.");
        assertThat(command.tags()).containsExactly("notification");
    }
}

