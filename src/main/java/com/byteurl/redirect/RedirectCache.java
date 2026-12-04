package com.byteurl.redirect;

import com.byteurl.link.LinkChanged;
import com.byteurl.link.LinkLookup;
import com.byteurl.link.LinkStatus;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Expiry;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

@Component
public class RedirectCache {

    private static final Logger log = LoggerFactory.getLogger(RedirectCache.class);
    private static final String KEY_PREFIX = "rd:";
    private static final Duration WARN_INTERVAL = Duration.ofMinutes(1);

    private final Cache<String, CachedRedirectEntry> l1;
    private final StringRedisTemplate redis;
    private final ObjectMapper mapper;
    private final LinkLookup linkLookup;
    private final RedirectProperties.Cache config;
    private final Clock clock;
    private final Counter l1Hit;
    private final Counter l1Miss;
    private final Counter l2Hit;
    private final Counter l2Miss;
    private final Counter dbHit;
    private final Counter dbMiss;
    private final Counter cacheErrors;
    private final AtomicReference<Instant> lastWarnAt = new AtomicReference<>();

    public RedirectCache(
            StringRedisTemplate redis,
            ObjectMapper mapper,
            LinkLookup linkLookup,
            RedirectProperties properties,
            MeterRegistry metrics,
            Clock clock) {
        this.redis = redis;
        this.mapper = mapper;
        this.linkLookup = linkLookup;
        this.config = properties.cache();
        this.clock = clock;
        this.l1 =
                Caffeine.newBuilder()
                        .maximumSize(config.l1MaxSize())
                        .ticker(() -> TimeUnit.MILLISECONDS.toNanos(clock.millis()))
                        .expireAfter(
                                new Expiry<String, CachedRedirectEntry>() {
                                    @Override
                                    public long expireAfterCreate(
                                            String key,
                                            CachedRedirectEntry value,
                                            long currentTime) {
                                        return l1Ttl(value, clock.instant(), config).toNanos();
                                    }

                                    @Override
                                    public long expireAfterUpdate(
                                            String key,
                                            CachedRedirectEntry value,
                                            long currentTime,
                                            long currentDuration) {
                                        return l1Ttl(value, clock.instant(), config).toNanos();
                                    }

                                    @Override
                                    public long expireAfterRead(
                                            String key,
                                            CachedRedirectEntry value,
                                            long currentTime,
                                            long currentDuration) {
                                        return currentDuration;
                                    }
                                })
                        .build();
        this.l1Hit =
                metrics.counter("byteurl_redirect_cache_total", "level", "l1", "result", "hit");
        this.l1Miss =
                metrics.counter("byteurl_redirect_cache_total", "level", "l1", "result", "miss");
        this.l2Hit =
                metrics.counter("byteurl_redirect_cache_total", "level", "l2", "result", "hit");
        this.l2Miss =
                metrics.counter("byteurl_redirect_cache_total", "level", "l2", "result", "miss");
        this.dbHit =
                metrics.counter("byteurl_redirect_cache_total", "level", "db", "result", "hit");
        this.dbMiss =
                metrics.counter("byteurl_redirect_cache_total", "level", "db", "result", "miss");
        this.cacheErrors = metrics.counter("byteurl_redirect_cache_errors_total");
    }

    public CachedRedirectEntry resolve(String code) {
        CachedRedirectEntry local = l1.getIfPresent(code);
        if (local != null) {
            l1Hit.increment();
            return local;
        }
        l1Miss.increment();

        CachedRedirectEntry remote = readRedis(code);
        if (remote != null) {
            l2Hit.increment();
            putL1IfCacheable(code, remote);
            return remote;
        }
        l2Miss.increment();

        CachedRedirectEntry loaded =
                linkLookup
                        .findByCode(code)
                        .map(
                                link -> {
                                    dbHit.increment();
                                    return CachedRedirectEntry.from(link);
                                })
                        .orElseGet(
                                () -> {
                                    dbMiss.increment();
                                    return CachedRedirectEntry.notFound(code);
                                });
        writeRedis(code, loaded);
        putL1IfCacheable(code, loaded);
        return loaded;
    }

    @EventListener
    public void onLinkChanged(LinkChanged event) {
        if (event == null || event.code() == null) return;
        l1.invalidate(event.code());
        try {
            redis.delete(redisKey(event.code()));
        } catch (RuntimeException exception) {
            cacheErrors.increment();
            warnRedisError("evict", exception);
        }
    }

    static Duration l1Ttl(CachedRedirectEntry entry, Instant now, RedirectProperties.Cache config) {
        if (!entry.found() || entry.deleted() || entry.status() != LinkStatus.ACTIVE) {
            return minDuration(config.l1Ttl(), config.negativeTtl());
        }
        if (entry.expiresAt() != null) {
            Duration remaining = Duration.between(now, entry.expiresAt());
            if (!remaining.isPositive()) return Duration.ZERO;
            return minDuration(config.l1Ttl(), remaining);
        }
        return config.l1Ttl();
    }

    static Duration l2Ttl(CachedRedirectEntry entry, Instant now, RedirectProperties.Cache config) {
        if (!entry.found() || entry.deleted() || entry.status() != LinkStatus.ACTIVE) {
            return config.negativeTtl();
        }
        if (entry.expiresAt() != null) {
            Duration remaining = Duration.between(now, entry.expiresAt());
            if (!remaining.isPositive()) return Duration.ZERO;
            return minDuration(config.l2Ttl(), remaining);
        }
        return config.l2Ttl();
    }

    private CachedRedirectEntry readRedis(String code) {
        try {
            String raw = redis.opsForValue().get(redisKey(code));
            if (raw == null || raw.isBlank()) return null;
            return mapper.readValue(raw, CachedRedirectEntry.class);
        } catch (JacksonException exception) {
            cacheErrors.increment();
            warnRedisError("deserialize", exception);
            return null;
        } catch (RuntimeException exception) {
            cacheErrors.increment();
            warnRedisError("read", exception);
            return null;
        }
    }

    private void writeRedis(String code, CachedRedirectEntry entry) {
        Duration ttl = l2Ttl(entry, clock.instant(), config);
        if (!ttl.isPositive()) return;
        try {
            String json = mapper.writeValueAsString(entry);
            redis.opsForValue().set(redisKey(code), json, ttl);
        } catch (JacksonException exception) {
            cacheErrors.increment();
            warnRedisError("serialize", exception);
        } catch (RuntimeException exception) {
            cacheErrors.increment();
            warnRedisError("write", exception);
        }
    }

    private void putL1IfCacheable(String code, CachedRedirectEntry entry) {
        if (l1Ttl(entry, clock.instant(), config).isPositive()) {
            l1.put(code, entry);
        }
    }

    private void warnRedisError(String operation, RuntimeException exception) {
        Instant now = clock.instant();
        Instant previous = lastWarnAt.get();
        if (previous == null || !now.isBefore(previous.plus(WARN_INTERVAL))) {
            if (lastWarnAt.compareAndSet(previous, now)) {
                log.warn(
                        "Redirect Redis {} failed; falling back to database ({})",
                        operation,
                        exception.getClass().getSimpleName());
            }
        }
    }

    private static Duration minDuration(Duration a, Duration b) {
        return a.compareTo(b) <= 0 ? a : b;
    }

    static String redisKey(String code) {
        return KEY_PREFIX + code;
    }
}
