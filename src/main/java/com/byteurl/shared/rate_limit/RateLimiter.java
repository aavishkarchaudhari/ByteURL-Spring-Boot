package com.byteurl.shared.rate_limit;

import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.BucketConfiguration;
import io.github.bucket4j.ConsumptionProbe;
import io.github.bucket4j.distributed.ExpirationAfterWriteStrategy;
import io.github.bucket4j.distributed.proxy.ProxyManager;
import io.github.bucket4j.redis.lettuce.Bucket4jLettuce;
import io.lettuce.core.api.async.RedisAsyncCommands;
import io.micrometer.core.instrument.MeterRegistry;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.stereotype.Component;

@Component
public class RateLimiter {
    private static final Logger log = LoggerFactory.getLogger(RateLimiter.class);
    private final RedisConnectionFactory connectionFactory;
    private final Map<String, RateLimitProperties.Policy> policies;
    private final MeterRegistry metrics;

    public RateLimiter(
            RedisConnectionFactory connectionFactory,
            RateLimitProperties properties,
            MeterRegistry metrics) {
        this.connectionFactory = connectionFactory;
        this.policies = properties.policies();
        this.metrics = metrics;
    }

    public void check(String policyName, String subject) {
        RateLimitProperties.Policy policy = policies.get(policyName);
        if (policy == null)
            throw new IllegalStateException("Missing rate-limit policy: " + policyName);
        String key = "byteurl:rate-limit:" + policyName + ":" + digest(subject);
        try (RedisConnection connection = connectionFactory.getConnection()) {
            @SuppressWarnings("unchecked")
            RedisAsyncCommands<byte[], byte[]> lettuce =
                    (RedisAsyncCommands<byte[], byte[]>) connection.getNativeConnection();
            ProxyManager<byte[]> manager =
                    Bucket4jLettuce.casBasedBuilder(lettuce)
                            .expirationAfterWrite(
                                    ExpirationAfterWriteStrategy
                                            .basedOnTimeForRefillingBucketUpToMax(
                                                    policy.refillPeriod()))
                            .build();
            BucketConfiguration configuration =
                    BucketConfiguration.builder()
                            .addLimit(
                                    Bandwidth.builder()
                                            .capacity(policy.capacity())
                                            .refillGreedy(
                                                    policy.refillTokens(), policy.refillPeriod())
                                            .build())
                            .build();
            var bucket =
                    manager.getProxy(key.getBytes(StandardCharsets.UTF_8), () -> configuration);
            ConsumptionProbe probe = bucket.tryConsumeAndReturnRemaining(1);
            if (!probe.isConsumed()) {
                metrics.counter("byteurl.auth.rate_limit.rejected", "policy", policyName)
                        .increment();
                throw new RateLimitExceededException(
                        Duration.ofNanos(Math.max(1, probe.getNanosToWaitForRefill())));
            }
        } catch (RateLimitExceededException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            metrics.counter("byteurl.auth.rate_limit.redis_unavailable", "policy", policyName)
                    .increment();
            log.warn(
                    "Auth rate limiter unavailable; allowing request policy={}",
                    policyName,
                    exception);
        }
    }

    private static String digest(String value) {
        try {
            return HexFormat.of()
                    .formatHex(
                            MessageDigest.getInstance("SHA-256")
                                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }
}
