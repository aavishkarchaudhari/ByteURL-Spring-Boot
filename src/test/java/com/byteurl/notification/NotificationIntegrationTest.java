package com.byteurl.notification;

import static org.assertj.core.api.Assertions.assertThat;

import com.byteurl.support.IntegrationTest;
import io.micrometer.core.instrument.MeterRegistry;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest
class NotificationIntegrationTest extends IntegrationTest {

    @Autowired private EmailService emailService;
    @Autowired private MeterRegistry meterRegistry;

    @Test
    void sendsEmailToMailpit() throws Exception {
        String recipient = "integration@example.com";
        emailService.send(
                new EmailMessage(
                        recipient,
                        EmailTemplate.VERIFY_EMAIL,
                        Map.of("name", "Integration User", "token", "integration-token")));

        HttpClient client = HttpClient.newHttpClient();
        HttpResponse<String> response = null;
        for (int attempt = 0; attempt < 30; attempt++) {
            response =
                    client.send(
                            HttpRequest.newBuilder(
                                            URI.create(
                                                    "http://"
                                                            + MAILPIT.getHost()
                                                            + ":"
                                                            + MAILPIT.getMappedPort(8025)
                                                            + "/api/v1/messages"))
                                    .GET()
                                    .build(),
                            HttpResponse.BodyHandlers.ofString());
            if (response.body().contains(recipient)) {
                break;
            }
            Thread.sleep(100);
        }
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).contains(recipient, "Verify your ByteURL email address");
        assertThat(
                        meterRegistry
                                .counter(
                                        "byteurl_notification_email_total",
                                        "template",
                                        "VERIFY_EMAIL",
                                        "result",
                                        "success")
                                .count())
                .isGreaterThan(0);
    }
}
