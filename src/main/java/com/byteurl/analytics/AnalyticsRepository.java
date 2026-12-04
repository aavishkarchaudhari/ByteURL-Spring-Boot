package com.byteurl.analytics;

import java.sql.PreparedStatement;
import java.sql.Types;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.stereotype.Repository;

@Repository
class AnalyticsRepository {

    private final JdbcOperations jdbc;

    AnalyticsRepository(JdbcOperations jdbc) {
        this.jdbc = jdbc;
    }

    void insertBatch(List<ClickRow> rows) {
        jdbc.batchUpdate(
                "insert into click_events (id, link_id, occurred_at, referrer, user_agent) values (?, ?, ?, ?, ?)",
                rows,
                rows.size(),
                (PreparedStatement ps, ClickRow row) -> {
                    ps.setObject(1, row.id());
                    ps.setObject(2, row.linkId());
                    ps.setObject(3, OffsetDateTime.ofInstant(row.occurredAt(), ZoneOffset.UTC));
                    if (row.referrer() == null) {
                        ps.setNull(4, Types.VARCHAR);
                    } else {
                        ps.setString(4, row.referrer());
                    }
                    if (row.userAgent() == null) {
                        ps.setNull(5, Types.VARCHAR);
                    } else {
                        ps.setString(5, row.userAgent());
                    }
                });
    }

    AnalyticsDtos.TotalsResponse findTotals(UUID linkId) {
        return jdbc.queryForObject(
                """
                select count(*) as total_clicks,
                       min(occurred_at) as first_click_at,
                       max(occurred_at) as last_click_at
                  from click_events
                 where link_id = ?
                """,
                (rs, rowNum) -> {
                    OffsetDateTime first = rs.getObject("first_click_at", OffsetDateTime.class);
                    OffsetDateTime last = rs.getObject("last_click_at", OffsetDateTime.class);
                    return new AnalyticsDtos.TotalsResponse(
                            linkId,
                            rs.getLong("total_clicks"),
                            first == null ? null : first.toInstant(),
                            last == null ? null : last.toInstant());
                },
                linkId);
    }

    Map<LocalDate, Long> findDailyCounts(
            UUID linkId, Instant startInclusive, Instant endExclusive) {
        Map<LocalDate, Long> counts = new LinkedHashMap<>();
        jdbc.query(
                """
                select (occurred_at at time zone 'UTC')::date as click_date,
                       count(*) as click_count
                  from click_events
                 where link_id = ?
                   and occurred_at >= ?
                   and occurred_at < ?
                 group by click_date
                 order by click_date asc
                """,
                ps -> {
                    ps.setObject(1, linkId);
                    ps.setObject(2, OffsetDateTime.ofInstant(startInclusive, ZoneOffset.UTC));
                    ps.setObject(3, OffsetDateTime.ofInstant(endExclusive, ZoneOffset.UTC));
                },
                rs -> {
                    LocalDate date = rs.getObject("click_date", LocalDate.class);
                    counts.put(date, rs.getLong("click_count"));
                });
        return counts;
    }

    List<AnalyticsDtos.RecentClick> findRecent(UUID linkId, int limit) {
        return jdbc.query(
                """
                select occurred_at, referrer, user_agent
                  from click_events
                 where link_id = ?
                 order by occurred_at desc, id desc
                 limit ?
                """,
                (rs, rowNum) ->
                        new AnalyticsDtos.RecentClick(
                                rs.getObject("occurred_at", OffsetDateTime.class).toInstant(),
                                rs.getString("referrer"),
                                rs.getString("user_agent")),
                linkId,
                limit);
    }

    int deleteOlderThan(Instant cutoff, int batchSize) {
        return jdbc.update(
                """
                delete from click_events
                 where id in (
                     select id
                       from click_events
                      where occurred_at < ?
                      order by occurred_at asc
                      limit ?
                 )
                """,
                OffsetDateTime.ofInstant(cutoff, ZoneOffset.UTC),
                batchSize);
    }

    record ClickRow(UUID id, UUID linkId, Instant occurredAt, String referrer, String userAgent) {}
}
