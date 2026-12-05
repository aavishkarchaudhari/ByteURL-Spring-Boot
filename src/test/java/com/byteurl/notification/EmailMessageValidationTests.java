package com.byteurl.notification;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.byteurl.notification.application.EmailServiceImpl;
import com.byteurl.notification.persistence.SmtpEmailSender;
import com.byteurl.shared.ValidationException;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Clock;
import java.util.Map;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.Test;

class EmailMessageValidationTests {

    @Test
    void rejectsHeaderInjectionRecipient() {
        var service = service();
        assertThatThrownBy(
                        () ->
                                service.send(
                                        new EmailMessage(
                                                "attacker@example.com\r\nBcc:evil@example.com",
                                                EmailTemplate.PASSWORD_RESET,
                                                Map.of())))
                .isInstanceOf(ValidationException.class)
                .hasMessage("Recipient email is invalid");
    }

    @Test
    void rejectsInvalidRecipient() {
        assertThatThrownBy(
                        () ->
                                service()
                                        .send(
                                                new EmailMessage(
                                                        "not-an-email",
                                                        EmailTemplate.PASSWORD_RESET,
                                                        Map.of())))
                .isInstanceOf(ValidationException.class)
                .hasMessage("Recipient email is invalid");
    }

    private EmailServiceImpl service() {
        return new EmailServiceImpl(
                (SmtpEmailSender) null,
                Executors.newVirtualThreadPerTaskExecutor(),
                new SimpleMeterRegistry(),
                Clock.systemUTC());
    }
}
