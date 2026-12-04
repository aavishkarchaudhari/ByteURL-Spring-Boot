package com.byteurl.analytics;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public final class AnalyticsDtos {

    private AnalyticsDtos() {}

    public record TotalsResponse(
            UUID linkId, long totalClicks, Instant firstClickAt, Instant lastClickAt) {}

    public record DailyClicks(LocalDate date, long clicks) {}

    public record HistoryResponse(
            UUID linkId, LocalDate from, LocalDate to, List<DailyClicks> days) {
        public HistoryResponse {
            days = days == null ? List.of() : List.copyOf(days);
        }
    }

    public record RecentClick(Instant occurredAt, String referrer, String userAgent) {}

    public record RecentResponse(UUID linkId, List<RecentClick> clicks) {
        public RecentResponse {
            clicks = clicks == null ? List.of() : List.copyOf(clicks);
        }
    }
}
