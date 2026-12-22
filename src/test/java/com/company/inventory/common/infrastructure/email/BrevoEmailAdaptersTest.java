package com.company.inventory.common.infrastructure.email;

import com.company.inventory.common.application.EmailDeliveryException;
import com.company.inventory.common.application.OutboundEmailPort;
import com.company.inventory.common.config.EmailProperties;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.mail.autoconfigure.MailHealthContributorAutoConfiguration;
import org.springframework.boot.mail.autoconfigure.MailSenderAutoConfiguration;
import org.springframework.boot.mail.health.MailHealthIndicator;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mail.MailAuthenticationException;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class BrevoEmailAdaptersTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(EmailProviderConfiguration.class);

    private static EmailProperties sampleProperties(EmailProperties.EmailProvider provider,
                                                    EmailProperties.BrevoTransport transport,
                                                    String fromAddress,
                                                    String apiKey) {
        return new EmailProperties(
                provider,
                fromAddress,
                "Enterprise Inventory",
                "support@company.com",
                "https://app.company.com",
                new EmailProperties.BrevoProperties(
                        transport,
                        "https://api.brevo.com/v3",
                        apiKey,
                        5000,
                        10000
                )
        );
    }

    @Test
    void selectsLoggingAdapterByDefaultEvenWithPlaceholderSecrets() {
        contextRunner
                .withPropertyValues(
                        "app.notifications.email.provider=logging",
                        "app.notifications.email.from-address=REPLACE_WITH_VERIFIED_SENDER_EMAIL",
                        "app.notifications.email.from-name=Enterprise Inventory",
                        "app.notifications.email.frontend-base-url=http://localhost:5173",
                        "app.notifications.email.brevo.transport=api",
                        "app.notifications.email.brevo.api-base-url=https://api.brevo.com/v3",
                        "app.notifications.email.brevo.api-key=REPLACE_WITH_BREVO_API_KEY",
                        "app.notifications.email.brevo.connect-timeout-ms=5000",
                        "app.notifications.email.brevo.read-timeout-ms=10000"
                )
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasSingleBean(OutboundEmailPort.class);
                    assertThat(context.getBean(OutboundEmailPort.class))
                            .isInstanceOf(LoggingOutboundEmailAdapter.class);
                });
    }

    @Test
    void failsStartupWhenBrevoApiIsEnabledWithPlaceholderApiKey() {
        contextRunner
                .withPropertyValues(
                        "app.notifications.email.provider=brevo",
                        "app.notifications.email.from-address=no-reply@company.com",
                        "app.notifications.email.from-name=Enterprise Inventory",
                        "app.notifications.email.frontend-base-url=http://localhost:5173",
                        "app.notifications.email.brevo.transport=api",
                        "app.notifications.email.brevo.api-base-url=https://api.brevo.com/v3",
                        "app.notifications.email.brevo.api-key=REPLACE_WITH_BREVO_API_KEY",
                        "app.notifications.email.brevo.connect-timeout-ms=5000",
                        "app.notifications.email.brevo.read-timeout-ms=10000"
                )
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void selectsBrevoApiAdapterWhenConfigured() {
        contextRunner
                .withPropertyValues(
                        "app.notifications.email.provider=brevo",
                        "app.notifications.email.from-address=no-reply@company.com",
                        "app.notifications.email.from-name=Enterprise Inventory",
                        "app.notifications.email.frontend-base-url=http://localhost:5173",
                        "app.notifications.email.brevo.transport=api",
                        "app.notifications.email.brevo.api-base-url=https://api.brevo.com/v3",
                        "app.notifications.email.brevo.api-key=xkeysib-test-secret",
                        "app.notifications.email.brevo.connect-timeout-ms=5000",
                        "app.notifications.email.brevo.read-timeout-ms=10000"
                )
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasSingleBean(OutboundEmailPort.class);
                    assertThat(context.getBean(OutboundEmailPort.class))
                            .isInstanceOf(BrevoApiOutboundEmailAdapter.class);
                });
    }

    @Test
    void selectsBrevoSmtpAdapterWhenConfigured() {
        JavaMailSender mailSender = mock(JavaMailSender.class);
        contextRunner
                .withBean(JavaMailSender.class, () -> mailSender)
                .withPropertyValues(
                        "app.notifications.email.provider=brevo",
                        "app.notifications.email.from-address=no-reply@company.com",
                        "app.notifications.email.from-name=Enterprise Inventory",
                        "app.notifications.email.frontend-base-url=http://localhost:5173",
                        "app.notifications.email.brevo.transport=smtp",
                        "app.notifications.email.brevo.api-base-url=https://api.brevo.com/v3",
                        "app.notifications.email.brevo.connect-timeout-ms=5000",
                        "app.notifications.email.brevo.read-timeout-ms=10000",
                        "spring.mail.host=smtp-relay.brevo.com",
                        "spring.mail.port=587",
                        "spring.mail.username=smtp-user@brevo.com",
                        "spring.mail.password=xsmtpsib-secret"
                )
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasSingleBean(OutboundEmailPort.class);
                    assertThat(context.getBean(OutboundEmailPort.class))
                            .isInstanceOf(BrevoSmtpOutboundEmailAdapter.class);
                });
    }

    @Test
    void brevoApiAdapterDispatchesTransactionalEmailAndParsesMessageId() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();

        server.expect(requestTo("https://api.brevo.com/v3/smtp/email"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("api-key", "xkeysib-test-secret"))
                .andExpect(jsonPath("$.sender.email").value("no-reply@company.com"))
                .andExpect(jsonPath("$.sender.name").value("Enterprise Inventory"))
                .andExpect(jsonPath("$.to[0].email").value("alice@example.com"))
                .andExpect(jsonPath("$.to[0].name").value("Alice"))
                .andExpect(jsonPath("$.replyTo.email").value("support@company.com"))
                .andExpect(jsonPath("$.subject").value("Order Confirmed"))
                .andExpect(jsonPath("$.htmlContent").value("<p>Confirmed</p>"))
                .andExpect(jsonPath("$.textContent").value("Confirmed"))
                .andExpect(jsonPath("$.tags[0]").value("notification"))
                .andRespond(withSuccess("{\"messageId\":\"<msg-123@brevo.com>\"}", MediaType.APPLICATION_JSON));

        BrevoApiOutboundEmailAdapter adapter = new BrevoApiOutboundEmailAdapter(
                sampleProperties(
                        EmailProperties.EmailProvider.BREVO,
                        EmailProperties.BrevoTransport.API,
                        "no-reply@company.com",
                        "xkeysib-test-secret"
                ),
                builder
        );

        String messageId = adapter.sendEmail(new OutboundEmailPort.OutboundEmailCommand(
                "alice@example.com",
                "Alice",
                "Order Confirmed",
                "<p>Confirmed</p>",
                "Confirmed",
                List.of("notification")
        ));

        assertThat(messageId).isEqualTo("<msg-123@brevo.com>");
        server.verify();
    }

    @Test
    void brevoApiAdapterClassifiesRetryableVsPermanentErrors() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();

        server.expect(requestTo("https://api.brevo.com/v3/smtp/email"))
                .andRespond(withStatus(HttpStatus.UNAUTHORIZED));
        server.expect(requestTo("https://api.brevo.com/v3/smtp/email"))
                .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS));

        BrevoApiOutboundEmailAdapter adapter = new BrevoApiOutboundEmailAdapter(
                sampleProperties(
                        EmailProperties.EmailProvider.BREVO,
                        EmailProperties.BrevoTransport.API,
                        "no-reply@company.com",
                        "xkeysib-test-secret"
                ),
                builder
        );

        OutboundEmailPort.OutboundEmailCommand command = new OutboundEmailPort.OutboundEmailCommand(
                "alice@example.com", null, "Subject", "<p>Body</p>", "Body", List.of()
        );

        assertThatThrownBy(() -> adapter.sendEmail(command))
                .isInstanceOf(EmailDeliveryException.class)
                .satisfies(ex -> assertThat(((EmailDeliveryException) ex).isRetryable()).isFalse());

        assertThatThrownBy(() -> adapter.sendEmail(command))
                .isInstanceOf(EmailDeliveryException.class)
                .satisfies(ex -> assertThat(((EmailDeliveryException) ex).isRetryable()).isTrue());

        server.verify();
    }

    @Test
    void brevoSmtpAdapterSendsMimeMessageAndClassifiesFailures() throws Exception {
        JavaMailSender mailSender = mock(JavaMailSender.class);
        MimeMessage mimeMessage = new MimeMessage(Session.getInstance(new Properties()));
        mimeMessage.setHeader("Message-ID", "<smtp-123@brevo.com>");
        when(mailSender.createMimeMessage()).thenReturn(mimeMessage);

        BrevoSmtpOutboundEmailAdapter adapter = new BrevoSmtpOutboundEmailAdapter(
                mailSender,
                sampleProperties(
                        EmailProperties.EmailProvider.BREVO,
                        EmailProperties.BrevoTransport.SMTP,
                        "no-reply@company.com",
                        null
                ),
                "smtp-relay.brevo.com",
                587,
                "smtp-user@brevo.com",
                "xsmtpsib-secret"
        );

        OutboundEmailPort.OutboundEmailCommand command = new OutboundEmailPort.OutboundEmailCommand(
                "bob@example.com", "Bob", "Reset Password", "<p>Reset</p>", "Reset", List.of("auth")
        );

        String messageId = adapter.sendEmail(command);
        assertThat(messageId).isEqualTo("<smtp-123@brevo.com>");
        assertThat(mimeMessage.getHeader("X-Mailin-Tag")).containsExactly("auth");
        verify(mailSender).send(mimeMessage);

        doThrow(new MailAuthenticationException("Bad credentials"))
                .when(mailSender).send(any(MimeMessage.class));
        assertThatThrownBy(() -> adapter.sendEmail(command))
                .isInstanceOf(EmailDeliveryException.class)
                .satisfies(ex -> assertThat(((EmailDeliveryException) ex).isRetryable()).isFalse());

        doThrow(new MailSendException("Temporary relay timeout"))
                .when(mailSender).send(any(MimeMessage.class));
        assertThatThrownBy(() -> adapter.sendEmail(command))
                .isInstanceOf(EmailDeliveryException.class)
                .satisfies(ex -> assertThat(((EmailDeliveryException) ex).isRetryable()).isTrue());
    }

    @Test
    void mailHealthIndicatorIsDisabledInDefaultAndTestProfiles() {
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(
                        MailSenderAutoConfiguration.class,
                        MailHealthContributorAutoConfiguration.class
                ))
                .withInitializer(new ConfigDataApplicationContextInitializer())
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasSingleBean(JavaMailSender.class);
                    assertThat(context).doesNotHaveBean(MailHealthIndicator.class);
                });

        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(
                        MailSenderAutoConfiguration.class,
                        MailHealthContributorAutoConfiguration.class
                ))
                .withPropertyValues("spring.profiles.active=test")
                .withInitializer(new ConfigDataApplicationContextInitializer())
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasSingleBean(JavaMailSender.class);
                    assertThat(context).doesNotHaveBean(MailHealthIndicator.class);
                });
    }
}

