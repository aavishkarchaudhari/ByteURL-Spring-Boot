package com.byteurl.analytics;

import com.byteurl.redirect.ClickEvent;
import com.byteurl.redirect.ClickEventPublisher;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.ReentrantLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Service;

@Service
public class ClickIngestionService implements ClickEventPublisher, SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(ClickIngestionService.class);

    private final ArrayBlockingQueue<QueuedClick> queue;
    private final AnalyticsRepository repository;
    private final AnalyticsProperties properties;
    private final MeterRegistry metrics;
    private final Counter recordedCounter;
    private final Counter droppedCounter;
    private final Counter flushErrorCounter;
    private final Timer flushTimer;
    private final SecureRandom random = new SecureRandom();
    private final ReentrantLock flushLock = new ReentrantLock();
    private final AtomicBoolean running = new AtomicBoolean(false);
    private volatile Thread workerThread;

    public ClickIngestionService(
            AnalyticsRepository repository, AnalyticsProperties properties, MeterRegistry metrics) {
        this.repository = repository;
        this.properties = properties;
        this.metrics = metrics;
        this.queue = new ArrayBlockingQueue<>(properties.queueCapacity());
        this.recordedCounter = metrics.counter("byteurl_analytics_recorded_total");
        this.droppedCounter = metrics.counter("byteurl_analytics_dropped_total");
        this.flushErrorCounter = metrics.counter("byteurl_analytics_flush_errors_total");
        this.flushTimer = metrics.timer("byteurl_analytics_flush_duration");
    }

    @Override
    public void publish(ClickEvent event) {
        if (event == null || event.linkId() == null || event.occurredAt() == null) return;
        QueuedClick item =
                new QueuedClick(
                        event.linkId(),
                        event.occurredAt(),
                        ReferrerNormalizer.normalize(event.referrer()),
                        ReferrerNormalizer.truncate(event.userAgent()));
        if (!queue.offer(item)) {
            droppedCounter.increment();
        }
    }

    public int flush() {
        flushLock.lock();
        try {
            int totalInserted = 0;
            int batchSize = properties.batchSize();
            List<QueuedClick> drained = new ArrayList<>(batchSize);
            while (queue.drainTo(drained, batchSize) > 0) {
                totalInserted += persistBatch(drained);
                drained.clear();
            }
            return totalInserted;
        } finally {
            flushLock.unlock();
        }
    }

    int pendingCount() {
        return queue.size();
    }

    void clearPendingForTest() {
        queue.clear();
    }

    @Override
    public void start() {
        if (running.compareAndSet(false, true)) {
            workerThread =
                    Thread.ofVirtual().name("analytics-click-flusher").start(this::runWorkerLoop);
        }
    }

    @Override
    public void stop() {
        running.set(false);
        Thread thread = workerThread;
        if (thread != null) {
            thread.interrupt();
            try {
                thread.join(TimeUnit.SECONDS.toMillis(5));
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
            }
        }
        flush();
    }

    @Override
    public boolean isRunning() {
        return running.get();
    }

    private void runWorkerLoop() {
        long intervalMillis = Math.max(1L, properties.flushInterval().toMillis());
        int batchSize = properties.batchSize();
        while (running.get()) {
            try {
                QueuedClick first = queue.poll(intervalMillis, TimeUnit.MILLISECONDS);
                if (first == null) continue;
                List<QueuedClick> batch = new ArrayList<>(batchSize);
                batch.add(first);
                queue.drainTo(batch, batchSize - 1);
                flushLock.lock();
                try {
                    persistBatch(batch);
                } finally {
                    flushLock.unlock();
                }
            } catch (InterruptedException exception) {
                if (!running.get()) {
                    Thread.currentThread().interrupt();
                    break;
                }
            } catch (RuntimeException exception) {
                log.warn(
                        "Analytics worker iteration failed ({})",
                        exception.getClass().getSimpleName());
            }
        }
    }

    private int persistBatch(List<QueuedClick> batch) {
        if (batch.isEmpty()) return 0;
        Timer.Sample sample = Timer.start(metrics);
        try {
            List<AnalyticsRepository.ClickRow> rows = new ArrayList<>(batch.size());
            for (QueuedClick item : batch) {
                rows.add(
                        new AnalyticsRepository.ClickRow(
                                newUuidV7(item.occurredAt()),
                                item.linkId(),
                                item.occurredAt(),
                                item.referrer(),
                                item.userAgent()));
            }
            repository.insertBatch(rows);
            recordedCounter.increment(rows.size());
            return rows.size();
        } catch (RuntimeException exception) {
            flushErrorCounter.increment();
            log.warn(
                    "Analytics batch flush failed size={} type={}",
                    batch.size(),
                    exception.getClass().getSimpleName());
            return 0;
        } finally {
            sample.stop(flushTimer);
        }
    }

    private UUID newUuidV7(Instant occurredAt) {
        long millis = occurredAt.toEpochMilli() & 0xffff_ffff_ffffL;
        long randA = random.nextInt(1 << 12);
        long msb = (millis << 16) | (0x7L << 12) | randA;
        long lsb = (random.nextLong() & 0x3fff_ffff_ffff_ffffL) | 0x8000_0000_0000_0000L;
        return new UUID(msb, lsb);
    }

    private record QueuedClick(
            UUID linkId, Instant occurredAt, String referrer, String userAgent) {}
}
