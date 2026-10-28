package com.byteurl.notification.application;

import com.byteurl.notification.EmailMessage;
import com.byteurl.notification.EmailService;
import com.byteurl.notification.persistence.SmtpEmailSender;
import com.byteurl.shared.ValidationException;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.ExecutorService;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
public class EmailServiceImpl implements EmailService {

    private static final Logger LOGGER = LoggerFactory.getLogger(EmailServiceImpl.class);
    private static final Pattern EMAIL =
            Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$", Pattern.CASE_INSENSITIVE);
    private final SmtpEmailSender sender;
    private final ExecutorService executor;
    private final MeterRegistry metrics;
    private final Clock clock;

    public EmailServiceImpl(
            SmtpEmailSender sender, ExecutorService executor, MeterRegistry metrics, Clock clock) {
        this.sender = sender;
        this.executor = executor;
        this.metrics = metrics;
        this.clock = clock;
    }

    @Override
    public void send(EmailMessage message) {
        validateRecipient(message.recipient());
        executor.submit(() -> sendInBackground(message));
    }

    private void sendInBackground(EmailMessage message) {
        Instant started = clock.instant();
        String template = message.template().name();
        try {
            sender.send(message);
            metrics.counter(
                            "byteurl_notification_email_total",
                            "template",
                            template,
                            "result",
                            "success")
                    .increment();
        } catch (Exception exception) {
            metrics.counter(
                            "byteurl_notification_email_total",
                            "template",
                            template,
                            "result",
                            "failure")
                    .increment();
            LOGGER.error(
                    "Email delivery failed for recipient {} using template {}",
                    mask(message.recipient()),
                    template,
                    exception);
        } finally {
            metrics.timer("byteurl_notification_email_duration", "template", template)
                    .record(Duration.between(started, clock.instant()));
        }
    }

    private static void validateRecipient(String recipient) {
        if (recipient == null
                || recipient.length() > 254
                || recipient.indexOf('\r') >= 0
                || recipient.indexOf('\n') >= 0
                || !EMAIL.matcher(recipient).matches()) {
            throw new ValidationException("INVALID_EMAIL_RECIPIENT", "Recipient email is invalid");
        }
    }

    private static String mask(String recipient) {
        int at = recipient.indexOf('@');
        return at <= 1
                ? "***" + recipient.substring(Math.max(at, 0))
                : recipient.charAt(0) + "***" + recipient.substring(at);
    }
}
