package com.byteurl.redirect;

import com.byteurl.link.LinkStatus;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.util.Locale;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
public class RedirectService {

    private static final Logger log = LoggerFactory.getLogger(RedirectService.class);

    private final RedirectCache cache;
    private final ClickEventPublisher clickPublisher;
    private final MeterRegistry metrics;
    private final Clock clock;
    private final Counter redirectCounter;
    private final Counter notFoundCounter;
    private final Counter expiredCounter;
    private final Counter clickErrorCounter;

    public RedirectService(
            RedirectCache cache,
            ClickEventPublisher clickPublisher,
            MeterRegistry metrics,
            Clock clock) {
        this.cache = cache;
        this.clickPublisher = clickPublisher;
        this.metrics = metrics;
        this.clock = clock;
        this.redirectCounter = metrics.counter("byteurl_redirect_total", "result", "redirect");
        this.notFoundCounter = metrics.counter("byteurl_redirect_total", "result", "not_found");
        this.expiredCounter = metrics.counter("byteurl_redirect_total", "result", "expired");
        this.clickErrorCounter = metrics.counter("byteurl_redirect_click_errors_total");
    }

    public Outcome resolve(String code, String referrer, String userAgent, String clientIp) {
        Timer.Sample sample = Timer.start(metrics);
        Outcome outcome = new Outcome(Result.NOT_FOUND, null);
        try {
            CachedRedirectEntry entry = cache.resolve(code);
            Instant now = clock.instant();
            outcome = evaluate(entry, now);
            switch (outcome.result()) {
                case REDIRECT -> {
                    redirectCounter.increment();
                    publishClick(entry, now, referrer, userAgent, clientIp);
                }
                case EXPIRED -> expiredCounter.increment();
                case NOT_FOUND -> notFoundCounter.increment();
            }
            return outcome;
        } finally {
            sample.stop(
                    metrics.timer(
                            "byteurl_redirect_duration", "result", outcome.result().metricValue()));
        }
    }

    static Outcome evaluate(CachedRedirectEntry entry, Instant now) {
        if (entry == null
                || !entry.found()
                || entry.deleted()
                || entry.status() != LinkStatus.ACTIVE) {
            return new Outcome(Result.NOT_FOUND, null);
        }
        if (entry.expiresAt() != null && !entry.expiresAt().isAfter(now)) {
            return new Outcome(Result.EXPIRED, null);
        }
        if (!isSafeHttpUrl(entry.destinationUrl())) {
            log.warn("Blocked redirect for non-HTTP(S) destination linkId={}", entry.id());
            return new Outcome(Result.NOT_FOUND, null);
        }
        return new Outcome(Result.REDIRECT, entry.destinationUrl());
    }

    static boolean isSafeHttpUrl(String destinationUrl) {
        if (destinationUrl == null || destinationUrl.isBlank()) return false;
        try {
            URI uri = URI.create(destinationUrl);
            String scheme = uri.getScheme();
            if (scheme == null) return false;
            String normalized = scheme.toLowerCase(Locale.ROOT);
            if (!normalized.equals("http") && !normalized.equals("https")) return false;
            return uri.getHost() != null && !uri.getHost().isBlank();
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }

    private void publishClick(
            CachedRedirectEntry entry,
            Instant now,
            String referrer,
            String userAgent,
            String clientIp) {
        try {
            clickPublisher.publish(new ClickEvent(entry.id(), now, referrer, userAgent, clientIp));
        } catch (RuntimeException exception) {
            clickErrorCounter.increment();
            log.warn("Click event publication failed linkId={}", entry.id(), exception);
        }
    }

    public record Outcome(Result result, String destinationUrl) {}

    public enum Result {
        REDIRECT("redirect"),
        NOT_FOUND("not_found"),
        EXPIRED("expired");

        private final String metricValue;

        Result(String metricValue) {
            this.metricValue = metricValue;
        }

        public String metricValue() {
            return metricValue;
        }
    }
}
