package com.byteurl.analytics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.byteurl.redirect.ClickEvent;
import com.byteurl.shared.BadRequestException;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class AnalyticsUnitTests {

    private static final Instant NOW = Instant.parse("2026-12-04T10:00:00Z");

    @Test
    void normalizesReferrerToSchemeAndHostAndTruncatesUserAgent() {
        assertThat(ReferrerNormalizer.normalize("https://News.Example.COM:8443/path?token=1#frag"))
                .isEqualTo("https://news.example.com");
        assertThat(ReferrerNormalizer.normalize("http://user:pass@example.org/a/b"))
                .isEqualTo("http://example.org");
        assertThat(ReferrerNormalizer.normalize("javascript:alert(1)")).isNull();
        assertThat(ReferrerNormalizer.normalize("not a uri")).isNull();
        assertThat(ReferrerNormalizer.normalize("   ")).isNull();
        assertThat(ReferrerNormalizer.normalize(null)).isNull();

        String longHost = "https://" + "a".repeat(220) + ".example.com/path";
        assertThat(ReferrerNormalizer.normalize(longHost)).hasSize(200);

        String longUa = "Agent/" + "x".repeat(250);
        assertThat(ReferrerNormalizer.truncate(longUa)).hasSize(200);
        assertThat(ReferrerNormalizer.truncate("  ")).isNull();
    }

    @Test
    void validatesHistoryDateRangesAndDefaults() {
        var defaults = AnalyticsService.resolveRange(null, null, NOW);
        assertThat(defaults.to()).isEqualTo(LocalDate.of(2026, 12, 4));
        assertThat(defaults.from()).isEqualTo(LocalDate.of(2026, 11, 5));

        var maxAllowed =
                AnalyticsService.resolveRange(
                        LocalDate.of(2025, 12, 4), LocalDate.of(2026, 12, 4), NOW);
        assertThat(maxAllowed.from()).isEqualTo(LocalDate.of(2025, 12, 4));

        assertThatThrownBy(
                        () ->
                                AnalyticsService.resolveRange(
                                        LocalDate.of(2026, 12, 5), LocalDate.of(2026, 12, 4), NOW))
                .isInstanceOf(BadRequestException.class)
                .extracting("errorCode")
                .isEqualTo("ANALYTICS_DATE_RANGE_INVALID");

        assertThatThrownBy(
                        () ->
                                AnalyticsService.resolveRange(
                                        LocalDate.of(2025, 12, 3), LocalDate.of(2026, 12, 4), NOW))
                .isInstanceOf(BadRequestException.class)
                .extracting("errorCode")
                .isEqualTo("ANALYTICS_DATE_RANGE_TOO_LARGE");
    }

    @Test
    void dropsEventsWhenQueueIsFullAndCountsMetrics() {
        AnalyticsRepository repository = mock(AnalyticsRepository.class);
        SimpleMeterRegistry metrics = new SimpleMeterRegistry();
        AnalyticsProperties props =
                new AnalyticsProperties(2, 500, Duration.ofSeconds(2), 365, 5000, "0 15 3 * * *");
        ClickIngestionService ingestion = new ClickIngestionService(repository, props, metrics);

        UUID linkId = UUID.randomUUID();
        ingestion.publish(
                new ClickEvent(
                        linkId,
                        NOW,
                        "https://ref.example/secret?q=1",
                        "UA/" + "z".repeat(250),
                        "198.51.100.10"));
        ingestion.publish(
                new ClickEvent(linkId, NOW.plusSeconds(1), null, "UA-2", "198.51.100.11"));
        ingestion.publish(
                new ClickEvent(linkId, NOW.plusSeconds(2), null, "UA-3", "198.51.100.12"));

        assertThat(metrics.counter("byteurl_analytics_dropped_total").count()).isEqualTo(1.0);
        assertThat(ingestion.flush()).isEqualTo(2);
        assertThat(metrics.counter("byteurl_analytics_recorded_total").count()).isEqualTo(2.0);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<AnalyticsRepository.ClickRow>> captor =
                ArgumentCaptor.forClass(List.class);
        verify(repository, times(1)).insertBatch(captor.capture());
        List<AnalyticsRepository.ClickRow> persisted = captor.getValue();
        assertThat(persisted).hasSize(2);
        assertThat(persisted.get(0).referrer()).isEqualTo("https://ref.example");
        assertThat(persisted.get(0).userAgent()).hasSize(200);
    }

    @Test
    void countsFlushErrorsWithoutThrowing() {
        AnalyticsRepository repository = mock(AnalyticsRepository.class);
        doThrow(new IllegalStateException("db down")).when(repository).insertBatch(anyList());
        SimpleMeterRegistry metrics = new SimpleMeterRegistry();
        AnalyticsProperties props =
                new AnalyticsProperties(10, 500, Duration.ofSeconds(2), 365, 5000, "0 15 3 * * *");
        ClickIngestionService ingestion = new ClickIngestionService(repository, props, metrics);

        ingestion.publish(new ClickEvent(UUID.randomUUID(), NOW, null, "UA", "198.51.100.1"));
        assertThat(ingestion.flush()).isZero();
        assertThat(metrics.counter("byteurl_analytics_flush_errors_total").count()).isEqualTo(1.0);
        assertThat(metrics.counter("byteurl_analytics_recorded_total").count()).isZero();
    }
}
