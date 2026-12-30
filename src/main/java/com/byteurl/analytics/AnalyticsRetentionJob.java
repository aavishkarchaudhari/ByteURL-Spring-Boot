package com.byteurl.analytics;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@Slf4j
public class AnalyticsRetentionJob {

    private static final int MAX_BATCHES_PER_RUN = 100;

    private final AnalyticsRepository repository;
    private final AnalyticsProperties properties;
    private final Clock clock;

    @Scheduled(cron = "${byteurl.analytics.retention-cron:0 15 3 * * *}", zone = "UTC")
    public int purgeExpiredClickEvents() {
        Instant cutoff = clock.instant().minus(Duration.ofDays(properties.retentionDays()));
        int batchSize = properties.retentionBatchSize();
        int totalDeleted = 0;
        for (int batch = 0; batch < MAX_BATCHES_PER_RUN; batch++) {
            int deleted = repository.deleteOlderThan(cutoff, batchSize);
            totalDeleted += deleted;
            if (deleted < batchSize) break;
        }
        if (totalDeleted > 0) {
            log.info(
                    "Purged {} expired click events older than {} days",
                    totalDeleted,
                    properties.retentionDays());
        }
        return totalDeleted;
    }
}
