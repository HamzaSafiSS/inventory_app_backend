package com.company.inventory.common.infrastructure.email;

import com.company.inventory.common.application.OutboundEmailPort;
import com.company.inventory.common.config.EmailProperties;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Duration;

/**
 * Selects the active {@link OutboundEmailPort} implementation purely from external configuration:
 * {@code app.notifications.email.provider} ({@code logging} | {@code brevo}) and
 * {@code app.notifications.email.brevo.transport} ({@code api} | {@code smtp}).
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(EmailProperties.class)
class EmailProviderConfiguration {

    @Bean
    @ConditionalOnProperty(name = "app.notifications.email.provider", havingValue = "logging", matchIfMissing = true)
    OutboundEmailPort loggingOutboundEmailAdapter() {
        return new LoggingOutboundEmailAdapter();
    }

    @Bean
    @ConditionalOnExpression(
            "'${app.notifications.email.provider:logging}'.equalsIgnoreCase('brevo') "
                    + "&& '${app.notifications.email.brevo.transport:api}'.equalsIgnoreCase('api')"
    )
    OutboundEmailPort brevoApiOutboundEmailAdapter(
            EmailProperties emailProperties,
            ObjectProvider<RestClient.Builder> restClientBuilderProvider
    ) {
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(emailProperties.brevo().connectTimeoutMs()))
                .build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(Duration.ofMillis(emailProperties.brevo().readTimeoutMs()));

        RestClient.Builder builder = restClientBuilderProvider.getIfAvailable(RestClient::builder)
                .requestFactory(requestFactory);
        return new BrevoApiOutboundEmailAdapter(emailProperties, builder);
    }

    @Bean
    @ConditionalOnExpression(
            "'${app.notifications.email.provider:logging}'.equalsIgnoreCase('brevo') "
                    + "&& '${app.notifications.email.brevo.transport:api}'.equalsIgnoreCase('smtp')"
    )
    OutboundEmailPort brevoSmtpOutboundEmailAdapter(
            ObjectProvider<JavaMailSender> mailSenderProvider,
            EmailProperties emailProperties,
            @Value("${spring.mail.host:}") String smtpHost,
            @Value("${spring.mail.port:0}") Integer smtpPort,
            @Value("${spring.mail.username:}") String smtpUsername,
            @Value("${spring.mail.password:}") String smtpPassword
    ) {
        JavaMailSender mailSender = mailSenderProvider.getIfAvailable(() -> {
            throw new IllegalStateException(
                    "JavaMailSender bean is not available; verify spring.mail.host (BREVO_SMTP_HOST) is configured"
            );
        });
        return new BrevoSmtpOutboundEmailAdapter(
                mailSender,
                emailProperties,
                smtpHost,
                smtpPort,
                smtpUsername,
                smtpPassword
        );
    }
}
