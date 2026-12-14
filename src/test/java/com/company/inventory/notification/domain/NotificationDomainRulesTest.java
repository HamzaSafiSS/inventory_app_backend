package com.company.inventory.notification.domain;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class NotificationDomainRulesTest {

    private static final UUID COMPANY_ID = UUID.randomUUID();
    private static final UUID RECIPIENT_ID = UUID.randomUUID();

    @Test
    void rendersPlaceholdersAndEscapesEmailVariables() {
        NotificationTemplateEntity template = template(
                NotificationChannel.EMAIL,
                "Order {{orderNumber}} confirmed",
                "Hello {{recipientName}}, order {{orderNumber}} is confirmed.",
                "recipientName,orderNumber"
        );

        String body = TemplateRenderer.render(template, Map.of(
                "recipientName", "<script>alert('x')</script>",
                "orderNumber", "SO-100"
        ));
        String subject = TemplateRenderer.renderSubject(template, Map.of(
                "recipientName", "Someone",
                "orderNumber", "SO-100"
        ));

        assertThat(subject).isEqualTo("Order SO-100 confirmed");
        assertThat(body)
                .contains("&lt;script&gt;alert(&#39;x&#39;)&lt;/script&gt;")
                .contains("SO-100")
                .doesNotContain("<script>");
    }

    @Test
    void rendersInAppNotificationsWithoutHtmlEncoding() {
        NotificationTemplateEntity template = template(
                NotificationChannel.IN_APP,
                null,
                "Order {{orderNumber}} for {{recipientName}}",
                "orderNumber,recipientName"
        );

        String body = TemplateRenderer.render(template, Map.of(
                "orderNumber", "SO-100",
                "recipientName", "A & B <Retail>"
        ));

        assertThat(body).isEqualTo("Order SO-100 for A & B <Retail>");
    }

    @Test
    void missingRequiredVariableFailsPermanently() {
        NotificationTemplateEntity template = template(
                NotificationChannel.IN_APP,
                null,
                "Order {{orderNumber}}",
                "orderNumber"
        );

        assertThatThrownBy(() -> TemplateRenderer.render(template, Map.of()))
                .isInstanceOf(TemplateRenderException.class)
                .hasMessageContaining("orderNumber");
    }

    @Test
    void unresolvedPlaceholderFailsPermanently() {
        NotificationTemplateEntity template = template(
                NotificationChannel.IN_APP,
                null,
                "Order {{orderNumber}} for {{unknown}}",
                "orderNumber"
        );

        assertThatThrownBy(() -> TemplateRenderer.render(template, Map.of("orderNumber", "SO-1")))
                .isInstanceOf(TemplateRenderException.class)
                .hasMessageContaining("unknown");
    }

    @Test
    void inAppNotificationLifecycleIsDeliveredThenRead() {
        NotificationEntity notification = notification(NotificationChannel.IN_APP);
        Instant deliveredAt = Instant.parse("2026-01-01T10:00:00Z");

        assertThat(notification.getStatus()).isEqualTo(NotificationStatus.PENDING);
        notification.markDelivered(deliveredAt);
        assertThat(notification.getStatus()).isEqualTo(NotificationStatus.DELIVERED);
        assertThat(notification.getDeliveredAt()).isEqualTo(deliveredAt);
        assertThat(notification.getSentAt()).isEqualTo(deliveredAt);

        notification.markProcessing();
        notification.markSent(deliveredAt.plusSeconds(5));
        assertThat(notification.getStatus()).isEqualTo(NotificationStatus.DELIVERED);

        Instant readAt = Instant.parse("2026-01-01T11:00:00Z");
        notification.read(readAt);
        assertThat(notification.getStatus()).isEqualTo(NotificationStatus.READ);
        assertThat(notification.getReadAt()).isEqualTo(readAt);

        notification.read(readAt.plusSeconds(30));
        assertThat(notification.getReadAt()).isEqualTo(readAt);
    }

    @Test
    void emailNotificationLifecycleMovesFromPendingToSent() {
        NotificationEntity notification = notification(NotificationChannel.EMAIL);
        Instant now = Instant.parse("2026-01-01T10:00:00Z");

        notification.markProcessing();
        assertThat(notification.getStatus()).isEqualTo(NotificationStatus.PROCESSING);
        notification.markSent(now);
        assertThat(notification.getStatus()).isEqualTo(NotificationStatus.SENT);
        assertThat(notification.getSentAt()).isEqualTo(now);

        notification.markFailed(now.plusSeconds(1));
        assertThat(notification.getStatus()).isEqualTo(NotificationStatus.SENT);
    }

    @Test
    void templateSelectorPrefersLanguageThenCompanyOverrideThenHighestVersion() {
        NotificationTemplateEntity platformEnV1 = new NotificationTemplateEntity(
                null, "ORDER_CONFIRMED", "ORDER_CONFIRMED", NotificationChannel.IN_APP,
                "EN v1", "EN v1", "orderNumber", "en", true, false, 1
        );
        NotificationTemplateEntity companyEnV1 = new NotificationTemplateEntity(
                COMPANY_ID, "ORDER_CONFIRMED", "ORDER_CONFIRMED", NotificationChannel.IN_APP,
                "Company EN v1", "Company EN v1", "orderNumber", "en", true, false, 1
        );
        NotificationTemplateEntity companyEnV2 = new NotificationTemplateEntity(
                COMPANY_ID, "ORDER_CONFIRMED", "ORDER_CONFIRMED", NotificationChannel.IN_APP,
                "Company EN v2", "Company EN v2", "orderNumber", "en", true, false, 2
        );
        NotificationTemplateEntity platformAmV1 = new NotificationTemplateEntity(
                null, "ORDER_CONFIRMED", "ORDER_CONFIRMED", NotificationChannel.IN_APP,
                "AM v1", "AM v1", "orderNumber", "am", true, false, 1
        );
        NotificationTemplateEntity otherCompanyAm = new NotificationTemplateEntity(
                UUID.randomUUID(), "ORDER_CONFIRMED", "ORDER_CONFIRMED", NotificationChannel.IN_APP,
                "Other AM", "Other AM", "orderNumber", "am", true, false, 1
        );

        List<NotificationTemplateEntity> amSelected = NotificationTemplateSelector.selectEffectiveForCompany(
                List.of(platformEnV1, companyEnV1, companyEnV2, platformAmV1, otherCompanyAm),
                COMPANY_ID,
                "am"
        );
        assertThat(amSelected).hasSize(1);
        assertThat(amSelected.getFirst().getSubject()).isEqualTo("AM v1");

        List<NotificationTemplateEntity> enSelected = NotificationTemplateSelector.selectEffectiveForCompany(
                List.of(platformEnV1, companyEnV1, companyEnV2, platformAmV1, otherCompanyAm),
                COMPANY_ID,
                "en"
        );
        assertThat(enSelected).hasSize(1);
        assertThat(enSelected.getFirst().getSubject()).isEqualTo("Company EN v2");
    }

    private NotificationEntity notification(NotificationChannel channel) {
        return new NotificationEntity(
                COMPANY_ID,
                NotificationRecipientType.INTERNAL_USER,
                RECIPIENT_ID,
                UUID.randomUUID(),
                "recipient@example.et",
                channel,
                "ORDER_CONFIRMED",
                "ORDER_CONFIRMED_" + channel.name(),
                "Subject",
                "Body",
                UUID.randomUUID(),
                "dedup-" + UUID.randomUUID(),
                "SalesOrder",
                UUID.randomUUID()
        );
    }

    private NotificationTemplateEntity template(
            NotificationChannel channel,
            String subject,
            String body,
            String variables
    ) {
        return new NotificationTemplateEntity(
                null,
                "TEST_" + channel.name(),
                "ORDER_CONFIRMED",
                channel,
                subject,
                body,
                variables,
                "en",
                true,
                false,
                1
        );
    }
}
