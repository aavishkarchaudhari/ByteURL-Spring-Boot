package com.byteurl.analytics;

import com.byteurl.link.LinkOperations;
import com.byteurl.shared.BadRequestException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AnalyticsService {

    static final int DEFAULT_HISTORY_DAYS = 30;
    static final int MAX_HISTORY_DAYS = 366;
    static final int DEFAULT_RECENT_LIMIT = 20;
    static final int MAX_RECENT_LIMIT = 100;

    private final LinkOperations links;
    private final AnalyticsRepository repository;
    private final Clock clock;

    public AnalyticsService(LinkOperations links, AnalyticsRepository repository, Clock clock) {
        this.links = links;
        this.repository = repository;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public AnalyticsDtos.TotalsResponse totals(UUID userId, UUID linkId) {
        requireOwnedLink(userId, linkId);
        return repository.findTotals(linkId);
    }

    @Transactional(readOnly = true)
    public AnalyticsDtos.HistoryResponse history(
            UUID userId, UUID linkId, LocalDate from, LocalDate to) {
        requireOwnedLink(userId, linkId);
        DateRange range = resolveRange(from, to, clock.instant());
        Instant startInclusive = range.from().atStartOfDay(ZoneOffset.UTC).toInstant();
        Instant endExclusive = range.to().plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant();
        Map<LocalDate, Long> counts =
                repository.findDailyCounts(linkId, startInclusive, endExclusive);
        List<AnalyticsDtos.DailyClicks> days = new ArrayList<>();
        for (LocalDate day = range.from(); !day.isAfter(range.to()); day = day.plusDays(1)) {
            days.add(new AnalyticsDtos.DailyClicks(day, counts.getOrDefault(day, 0L)));
        }
        return new AnalyticsDtos.HistoryResponse(linkId, range.from(), range.to(), days);
    }

    @Transactional(readOnly = true)
    public AnalyticsDtos.RecentResponse recent(UUID userId, UUID linkId, int limit) {
        requireOwnedLink(userId, linkId);
        if (limit < 1 || limit > MAX_RECENT_LIMIT) {
            throw new BadRequestException(
                    "ANALYTICS_LIMIT_INVALID", "limit must be between 1 and " + MAX_RECENT_LIMIT);
        }
        return new AnalyticsDtos.RecentResponse(linkId, repository.findRecent(linkId, limit));
    }

    static DateRange resolveRange(LocalDate from, LocalDate to, Instant now) {
        LocalDate today = now.atZone(ZoneOffset.UTC).toLocalDate();
        LocalDate resolvedTo = to != null ? to : today;
        LocalDate resolvedFrom =
                from != null ? from : resolvedTo.minusDays(DEFAULT_HISTORY_DAYS - 1L);
        if (resolvedFrom.isAfter(resolvedTo)) {
            throw new BadRequestException(
                    "ANALYTICS_DATE_RANGE_INVALID", "from must be on or before to");
        }
        long inclusiveDays = ChronoUnit.DAYS.between(resolvedFrom, resolvedTo) + 1L;
        if (inclusiveDays > MAX_HISTORY_DAYS) {
            throw new BadRequestException(
                    "ANALYTICS_DATE_RANGE_TOO_LARGE",
                    "Date range must not exceed " + MAX_HISTORY_DAYS + " days");
        }
        return new DateRange(resolvedFrom, resolvedTo);
    }

    private void requireOwnedLink(UUID userId, UUID linkId) {
        links.get(userId, linkId);
    }

    record DateRange(LocalDate from, LocalDate to) {}
}
