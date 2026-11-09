package com.byteurl.notification;

import static org.assertj.core.api.Assertions.assertThat;

import com.byteurl.notification.application.EmailTemplateRenderer;
import com.byteurl.notification.application.NotificationConfiguration;
import com.byteurl.notification.application.NotificationProperties;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

class EmailTemplateRendererTests {

    private EmailTemplateRenderer renderer;

    @BeforeEach
    void setUp() {
        try (var context = new AnnotationConfigApplicationContext()) {
            context.registerBean(
                    NotificationProperties.class,
                    () ->
                            new NotificationProperties(
                                    "hello@byteurl.local", "ByteURL", "http://localhost:3000"));
            context.register(NotificationConfiguration.class);
            context.register(EmailTemplateRenderer.class);
            context.refresh();
            renderer = context.getBean(EmailTemplateRenderer.class);
            assertRendered(EmailTemplate.VERIFY_EMAIL);
            assertRendered(EmailTemplate.PASSWORD_RESET);
            assertPasswordChangedRendered();
        }
    }

    @Test
    void maliciousNameIsEscapedInHtml() {
        try (var context = new AnnotationConfigApplicationContext()) {
            context.registerBean(
                    NotificationProperties.class,
                    () ->
                            new NotificationProperties(
                                    "hello@byteurl.local", "ByteURL", "http://localhost:3000"));
            context.register(NotificationConfiguration.class);
            context.register(EmailTemplateRenderer.class);
            context.refresh();
            var result =
                    context.getBean(EmailTemplateRenderer.class)
                            .render(
                                    new EmailMessage(
                                            "user@example.com",
                                            EmailTemplate.VERIFY_EMAIL,
                                            Map.of(
                                                    "name",
                                                    "<script>alert(1)</script>",
                                                    "token",
                                                    "abc")));
            assertThat(result.html()).doesNotContain("<script>alert(1)</script>");
            assertThat(result.html()).contains("&lt;script&gt;");
        }
    }

    private void assertRendered(EmailTemplate template) {
        var result =
                renderer.render(
                        new EmailMessage(
                                "user@example.com",
                                template,
                                Map.of("name", "Ada", "token", "abc")));
        assertThat(result.html()).contains("ByteURL", "http://localhost:3000");
        assertThat(result.text()).contains("ByteURL", "http://localhost:3000");
    }

    private void assertPasswordChangedRendered() {
        var result =
                renderer.render(
                        new EmailMessage(
                                "user@example.com",
                                EmailTemplate.PASSWORD_CHANGED,
                                Map.of("changedAt", "2026-11-09T12:00:00Z")));
        assertThat(result.html())
                .contains("password was changed", "2026-11-09T12:00:00Z", "If this was not you")
                .doesNotContain("href=", "http://localhost:3000");
        assertThat(result.text())
                .contains("password was changed", "2026-11-09T12:00:00Z", "If this was not you")
                .doesNotContain("http://localhost:3000");
    }
}
