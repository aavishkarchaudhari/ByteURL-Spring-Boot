package com.byteurl.redirect;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.byteurl.link.LinkLookup;
import com.byteurl.link.LinkStatus;
import com.byteurl.link.ResolvedLink;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

class RedirectServiceTests {

    private static final Instant NOW = Instant.parse("2026-11-12T10:00:00Z");

    @Test
    void capsL1AndL2TtlsByExpiryAndAppliesNegativeTtl() {
        RedirectProperties.Cache config =
                new RedirectProperties.Cache(
                        Duration.ofSeconds(30),
                        10_000,
                        Duration.ofMinutes(5),
                        Duration.ofSeconds(60));

        CachedRedirectEntry noExpiry =
                new CachedRedirectEntry(
                        true,
                        UUID.randomUUID(),
                        "abc1234",
                        "https://example.com",
                        LinkStatus.ACTIVE,
                        null,
                        false);
        assertThat(RedirectCache.l1Ttl(noExpiry, NOW, config)).isEqualTo(Duration.ofSeconds(30));
        assertThat(RedirectCache.l2Ttl(noExpiry, NOW, config)).isEqualTo(Duration.ofMinutes(5));

        CachedRedirectEntry shortExpiry =
                new CachedRedirectEntry(
                        true,
                        UUID.randomUUID(),
                        "abc1234",
                        "https://example.com",
                        LinkStatus.ACTIVE,
                        NOW.plusSeconds(10),
                        false);
        assertThat(RedirectCache.l1Ttl(shortExpiry, NOW, config)).isEqualTo(Duration.ofSeconds(10));
        assertThat(RedirectCache.l2Ttl(shortExpiry, NOW, config)).isEqualTo(Duration.ofSeconds(10));

        CachedRedirectEntry mediumExpiry =
                new CachedRedirectEntry(
                        true,
                        UUID.randomUUID(),
                        "abc1234",
                        "https://example.com",
                        LinkStatus.ACTIVE,
                        NOW.plusSeconds(120),
                        false);
        assertThat(RedirectCache.l1Ttl(mediumExpiry, NOW, config))
                .isEqualTo(Duration.ofSeconds(30));
        assertThat(RedirectCache.l2Ttl(mediumExpiry, NOW, config))
                .isEqualTo(Duration.ofSeconds(120));

        CachedRedirectEntry alreadyExpired =
                new CachedRedirectEntry(
                        true,
                        UUID.randomUUID(),
                        "abc1234",
                        "https://example.com",
                        LinkStatus.ACTIVE,
                        NOW,
                        false);
        assertThat(RedirectCache.l1Ttl(alreadyExpired, NOW, config)).isEqualTo(Duration.ZERO);
        assertThat(RedirectCache.l2Ttl(alreadyExpired, NOW, config)).isEqualTo(Duration.ZERO);

        CachedRedirectEntry sentinel = CachedRedirectEntry.notFound("missing");
        assertThat(RedirectCache.l1Ttl(sentinel, NOW, config)).isEqualTo(Duration.ofSeconds(30));
        assertThat(RedirectCache.l2Ttl(sentinel, NOW, config)).isEqualTo(Duration.ofSeconds(60));

        CachedRedirectEntry disabled =
                new CachedRedirectEntry(
                        true,
                        UUID.randomUUID(),
                        "abc1234",
                        "https://example.com",
                        LinkStatus.DISABLED,
                        null,
                        false);
        assertThat(RedirectCache.l1Ttl(disabled, NOW, config)).isEqualTo(Duration.ofSeconds(30));
        assertThat(RedirectCache.l2Ttl(disabled, NOW, config)).isEqualTo(Duration.ofSeconds(60));
    }

    @Test
    void evaluatesActiveDisabledDeletedExpiredAndUnsafeDestinations() {
        UUID id = UUID.randomUUID();

        var active =
                new CachedRedirectEntry(
                        true,
                        id,
                        "abc1234",
                        "https://example.com/ok",
                        LinkStatus.ACTIVE,
                        NOW.plusSeconds(1),
                        false);
        assertThat(RedirectService.evaluate(active, NOW))
                .isEqualTo(
                        new RedirectService.Outcome(
                                RedirectService.Result.REDIRECT, "https://example.com/ok"));

        var atExpiry =
                new CachedRedirectEntry(
                        true,
                        id,
                        "abc1234",
                        "https://example.com/ok",
                        LinkStatus.ACTIVE,
                        NOW,
                        false);
        assertThat(RedirectService.evaluate(atExpiry, NOW))
                .isEqualTo(new RedirectService.Outcome(RedirectService.Result.EXPIRED, null));

        var disabled =
                new CachedRedirectEntry(
                        true,
                        id,
                        "abc1234",
                        "https://example.com/ok",
                        LinkStatus.DISABLED,
                        null,
                        false);
        assertThat(RedirectService.evaluate(disabled, NOW))
                .isEqualTo(new RedirectService.Outcome(RedirectService.Result.NOT_FOUND, null));

        var deletedAndExpired =
                new CachedRedirectEntry(
                        true,
                        id,
                        "abc1234",
                        "https://example.com/ok",
                        LinkStatus.ACTIVE,
                        NOW.minusSeconds(10),
                        true);
        assertThat(RedirectService.evaluate(deletedAndExpired, NOW))
                .isEqualTo(new RedirectService.Outcome(RedirectService.Result.NOT_FOUND, null));

        var unsafe =
                new CachedRedirectEntry(
                        true, id, "abc1234", "javascript:alert(1)", LinkStatus.ACTIVE, null, false);
        assertThat(RedirectService.evaluate(unsafe, NOW))
                .isEqualTo(new RedirectService.Outcome(RedirectService.Result.NOT_FOUND, null));

        assertThat(RedirectService.evaluate(CachedRedirectEntry.notFound("missing"), NOW))
                .isEqualTo(new RedirectService.Outcome(RedirectService.Result.NOT_FOUND, null));
    }

    @Test
    void cachesSentinelAndPositiveEntriesInL1UsingInjectedClock() {
        MutableClock clock = new MutableClock(NOW);
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        @SuppressWarnings("unchecked")
        ValueOperations<String, String> ops = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(ops);
        when(ops.get(any())).thenReturn(null);
        LinkLookup lookup = mock(LinkLookup.class);
        when(lookup.findByCode("missing")).thenReturn(Optional.empty());
        ObjectMapper mapper = JsonMapper.builder().build();
        MeterRegistry metrics = new SimpleMeterRegistry();

        RedirectCache cache =
                new RedirectCache(
                        redis, mapper, lookup, new RedirectProperties(null), metrics, clock);

        CachedRedirectEntry first = cache.resolve("missing");
        CachedRedirectEntry second = cache.resolve("missing");
        assertThat(first.found()).isFalse();
        assertThat(second.found()).isFalse();
        verify(lookup, times(1)).findByCode("missing");
        assertThat(
                        metrics.counter(
                                        "byteurl_redirect_cache_total",
                                        "level",
                                        "l1",
                                        "result",
                                        "hit")
                                .count())
                .isEqualTo(1.0);

        clock.advance(Duration.ofSeconds(31));
        cache.resolve("missing");
        verify(lookup, times(2)).findByCode("missing");
    }

    @Test
    void truncatesClickHeadersAndSwallowsClickPublisherFailures() {
        RedirectCache cache = mock(RedirectCache.class);
        UUID id = UUID.randomUUID();
        when(cache.resolve("abc1234"))
                .thenReturn(
                        CachedRedirectEntry.from(
                                new ResolvedLink(
                                        id,
                                        "abc1234",
                                        "https://example.com",
                                        LinkStatus.ACTIVE,
                                        null,
                                        false)));
        ClickEventPublisher publisher = mock(ClickEventPublisher.class);
        SimpleMeterRegistry metrics = new SimpleMeterRegistry();
        RedirectService service =
                new RedirectService(cache, publisher, metrics, Clock.fixed(NOW, ZoneOffset.UTC));

        String longRef = "https://ref.example/" + "a".repeat(250);
        String longUa = "Agent/" + "b".repeat(250);
        var outcome = service.resolve("abc1234", longRef, longUa, "203.0.113.10");

        assertThat(outcome.result()).isEqualTo(RedirectService.Result.REDIRECT);
        ArgumentCaptor<ClickEvent> captor = ArgumentCaptor.forClass(ClickEvent.class);
        verify(publisher).publish(captor.capture());
        assertThat(captor.getValue().linkId()).isEqualTo(id);
        assertThat(captor.getValue().occurredAt()).isEqualTo(NOW);
        assertThat(captor.getValue().referrer()).hasSize(200);
        assertThat(captor.getValue().userAgent()).hasSize(200);
        assertThat(captor.getValue().clientIp()).isEqualTo("203.0.113.10");
        assertThat(captor.getValue().toString()).doesNotContain("203.0.113.10");

        doThrow(new IllegalStateException("downstream down")).when(publisher).publish(any());
        var resilientOutcome = service.resolve("abc1234", null, null, "203.0.113.10");
        assertThat(resilientOutcome.result()).isEqualTo(RedirectService.Result.REDIRECT);
        assertThat(metrics.counter("byteurl_redirect_click_errors_total").count()).isEqualTo(1.0);
        assertThat(metrics.counter("byteurl_redirect_total", "result", "redirect").count())
                .isEqualTo(2.0);
    }

    private static final class MutableClock extends Clock {
        private final AtomicReference<Instant> current;

        MutableClock(Instant initial) {
            this.current = new AtomicReference<>(initial);
        }

        void advance(Duration delta) {
            current.updateAndGet(instant -> instant.plus(delta));
        }

        @Override
        public java.time.ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return current.get();
        }
    }
}
