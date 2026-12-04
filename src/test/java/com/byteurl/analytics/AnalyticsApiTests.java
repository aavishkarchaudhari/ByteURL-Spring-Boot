package com.byteurl.analytics;

import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.byteurl.identity.SecurityProperties;
import com.byteurl.identity.application.IdentitySecurityConfiguration;
import com.byteurl.link.LinkDtos;
import com.byteurl.link.LinkOperations;
import com.byteurl.link.LinkStatus;
import com.byteurl.shared.NotFoundException;
import com.byteurl.shared.web.CorrelationIdFilter;
import com.byteurl.shared.web.ProblemDetailsAdvice;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(controllers = AnalyticsController.class)
@Import({
    AnalyticsService.class,
    CorrelationIdFilter.class,
    ProblemDetailsAdvice.class,
    IdentitySecurityConfiguration.class,
    AnalyticsApiTests.TestConfig.class
})
class AnalyticsApiTests {

    private static final Instant NOW = Instant.parse("2026-12-04T12:00:00Z");
    private static final UUID USER_ID = UUID.fromString("11111111-1111-7111-8111-111111111111");
    private static final UUID OTHER_ID = UUID.fromString("22222222-2222-7222-8222-222222222222");
    private static final UUID LINK_ID = UUID.fromString("33333333-3333-7333-8333-333333333333");

    @Autowired private MockMvc mvc;
    @MockitoBean private LinkOperations links;
    @MockitoBean private AnalyticsRepository repository;
    @MockitoBean private JwtDecoder jwtDecoder;

    @Test
    void requiresAuthentication() throws Exception {
        mvc.perform(get("/api/v1/links/{id}/analytics/totals", LINK_ID))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTH_UNAUTHENTICATED"));
        mvc.perform(get("/api/v1/links/{id}/analytics/history", LINK_ID))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/links/{id}/analytics/recent", LINK_ID))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void hidesOtherUsersLinksWith404() throws Exception {
        when(links.get(OTHER_ID, LINK_ID))
                .thenThrow(new NotFoundException("LINK_NOT_FOUND", "Link was not found."));

        mvc.perform(
                        get("/api/v1/links/{id}/analytics/totals", LINK_ID)
                                .with(jwt().jwt(token -> token.subject(OTHER_ID.toString()))))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("LINK_NOT_FOUND"));
    }

    @Test
    void returnsTotalsHistoryWithEdgeDatesAndRecentClicks() throws Exception {
        stubOwnedLink();
        when(repository.findTotals(LINK_ID))
                .thenReturn(
                        new AnalyticsDtos.TotalsResponse(
                                LINK_ID,
                                5L,
                                Instant.parse("2026-12-01T09:00:00Z"),
                                Instant.parse("2026-12-04T11:30:00Z")));
        mvc.perform(
                        get("/api/v1/links/{id}/analytics/totals", LINK_ID)
                                .with(jwt().jwt(token -> token.subject(USER_ID.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.linkId").value(LINK_ID.toString()))
                .andExpect(jsonPath("$.totalClicks").value(5))
                .andExpect(jsonPath("$.firstClickAt").value("2026-12-01T09:00:00Z"))
                .andExpect(jsonPath("$.lastClickAt").value("2026-12-04T11:30:00Z"));

        when(repository.findDailyCounts(
                        LINK_ID,
                        Instant.parse("2026-12-02T00:00:00Z"),
                        Instant.parse("2026-12-05T00:00:00Z")))
                .thenReturn(
                        Map.of(
                                LocalDate.of(2026, 12, 2), 2L,
                                LocalDate.of(2026, 12, 4), 3L));

        mvc.perform(
                        get(
                                        "/api/v1/links/{id}/analytics/history?from=2026-12-02&to=2026-12-04",
                                        LINK_ID)
                                .with(jwt().jwt(token -> token.subject(USER_ID.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.from").value("2026-12-02"))
                .andExpect(jsonPath("$.to").value("2026-12-04"))
                .andExpect(jsonPath("$.days.length()").value(3))
                .andExpect(jsonPath("$.days[0].date").value("2026-12-02"))
                .andExpect(jsonPath("$.days[0].clicks").value(2))
                .andExpect(jsonPath("$.days[1].date").value("2026-12-03"))
                .andExpect(jsonPath("$.days[1].clicks").value(0))
                .andExpect(jsonPath("$.days[2].date").value("2026-12-04"))
                .andExpect(jsonPath("$.days[2].clicks").value(3));

        when(repository.findRecent(LINK_ID, 20))
                .thenReturn(
                        List.of(
                                new AnalyticsDtos.RecentClick(
                                        Instant.parse("2026-12-04T11:30:00Z"),
                                        "https://news.example",
                                        "TestAgent/1.0")));
        mvc.perform(
                        get("/api/v1/links/{id}/analytics/recent", LINK_ID)
                                .with(jwt().jwt(token -> token.subject(USER_ID.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.clicks.length()").value(1))
                .andExpect(jsonPath("$.clicks[0].referrer").value("https://news.example"))
                .andExpect(jsonPath("$.clicks[0].userAgent").value("TestAgent/1.0"))
                .andExpect(jsonPath("$.clicks[0].clientIp").doesNotExist());
    }

    @Test
    void validatesHistoryRangeAndRecentLimit() throws Exception {
        stubOwnedLink();

        mvc.perform(
                        get(
                                        "/api/v1/links/{id}/analytics/history?from=2026-12-05&to=2026-12-04",
                                        LINK_ID)
                                .with(jwt().jwt(token -> token.subject(USER_ID.toString()))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ANALYTICS_DATE_RANGE_INVALID"));

        mvc.perform(
                        get(
                                        "/api/v1/links/{id}/analytics/history?from=2025-12-03&to=2026-12-04",
                                        LINK_ID)
                                .with(jwt().jwt(token -> token.subject(USER_ID.toString()))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ANALYTICS_DATE_RANGE_TOO_LARGE"));

        mvc.perform(
                        get("/api/v1/links/{id}/analytics/history?from=not-a-date", LINK_ID)
                                .with(jwt().jwt(token -> token.subject(USER_ID.toString()))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("REQUEST_VALIDATION_FAILED"));

        mvc.perform(
                        get("/api/v1/links/{id}/analytics/recent?limit=0", LINK_ID)
                                .with(jwt().jwt(token -> token.subject(USER_ID.toString()))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ANALYTICS_LIMIT_INVALID"));

        mvc.perform(
                        get("/api/v1/links/{id}/analytics/recent?limit=101", LINK_ID)
                                .with(jwt().jwt(token -> token.subject(USER_ID.toString()))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ANALYTICS_LIMIT_INVALID"));
    }

    private void stubOwnedLink() {
        when(links.get(USER_ID, LINK_ID))
                .thenReturn(
                        new LinkDtos.Response(
                                LINK_ID,
                                "abc1234",
                                "http://localhost:8080/abc1234",
                                "https://example.com",
                                "Example",
                                LinkStatus.ACTIVE,
                                null,
                                NOW,
                                NOW));
    }

    @org.springframework.boot.test.context.TestConfiguration(proxyBeanMethods = false)
    @EnableConfigurationProperties(SecurityProperties.class)
    static class TestConfig {
        @Bean
        Clock clock() {
            return Clock.fixed(NOW, ZoneOffset.UTC);
        }
    }
}
