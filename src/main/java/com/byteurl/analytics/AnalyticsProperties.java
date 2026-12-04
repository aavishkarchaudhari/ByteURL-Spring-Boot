package com.byteurl.analytics;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("byteurl.analytics")
public record AnalyticsProperties(
        int queueCapacity,
        int batchSize,
        Duration flushInterval,
        int retentionDays,
        int retentionBatchSize,
        String retentionCron) {

    public AnalyticsProperties {
        if (queueCapacity < 1) queueCapacity = 10_000;
        if (batchSize < 1) batchSize = 500;
        flushInterval = flushInterval == null ? Duration.ofSeconds(2) : flushInterval;
        if (!flushInterval.isPositive()) {
            throw new IllegalArgumentException("byteurl.analytics.flush-interval must be positive");
        }
        if (retentionDays < 1) retentionDays = 365;
        if (retentionBatchSize < 1) retentionBatchSize = 5000;
        retentionCron =
                (retentionCron == null || retentionCron.isBlank()) ? "0 15 3 * * *" : retentionCron;
    }
}
