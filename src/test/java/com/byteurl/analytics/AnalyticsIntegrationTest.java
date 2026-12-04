package com.byteurl.analytics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.byteurl.redirect.ClickEvent;
import com.byteurl.support.IntegrationTest;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AnalyticsIntegrationTest extends IntegrationTest {

    @Autowired private MockMvc mvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private JwtEncoder jwtEncoder;
    @Autowired private ObjectMapper mapper;
    @Autowired private ClickIngestionService ingestion;
    @Autowired private AnalyticsRepository repository;
    @Autowired private AnalyticsRetentionJob retentionJob;
    @Autowired private MeterRegistry metrics;
    @Autowired private Clock clock;

    private UUID owner;
    private UUID other;
    private String token;
    private String otherToken;

    @BeforeEach
    void setUp() {
        ingestion.clearPendingForTest();
        jdbc.update("delete from click_events");
        jdbc.update("delete from links");
        jdbc.update("delete from password_reset_tokens");
        jdbc.update("delete from refresh_tokens");
        jdbc.update("delete from email_verifications");
        jdbc.update("delete from users");
        owner = addUser("analytics-owner");
        other = addUser("analytics-other");
        token = tokenFor(owner);
        otherToken = tokenFor(other);
    }

    @Test
    void recordsActiveRedirectsAndIgnoresDisabledOrMissingWithoutStoringIp() throws Exception {
        JsonNode active = createLink("https://example.com/tracked");
        UUID activeId = UUID.fromString(active.get("id").asText());
        String activeCode = active.get("code").asText();

        for (int i = 0; i < 4; i++) {
            mvc.perform(
                            get("/" + activeCode)
                                    .header(
                                            HttpHeaders.REFERER,
                                            "https://News.Example/article?secret=token123")
                                    .header(HttpHeaders.USER_AGENT, "ByteUrlTestAgent/1.0")
                                    .with(
                                            req -> {
                                                req.setRemoteAddr("198.51.100.77");
                                                return req;
                                            }))
                    .andExpect(status().isFound());
        }

        JsonNode disabled = createLink("https://example.com/disabled");
        UUID disabledId = UUID.fromString(disabled.get("id").asText());
        String disabledCode = disabled.get("code").asText();
        mvc.perform(
                        patch("/api/v1/links/{id}", disabledId)
                                .header("Authorization", "Bearer " + token)
                                .contentType("application/json")
                                .content("{\"status\":\"DISABLED\"}"))
                .andExpect(status().isOk());

        mvc.perform(get("/" + disabledCode)).andExpect(status().isNotFound());
        mvc.perform(get("/missingCode99")).andExpect(status().isNotFound());

        ingestion.flush();

        mvc.perform(
                        get("/api/v1/links/{id}/analytics/totals", activeId)
                                .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalClicks").value(4))
                .andExpect(jsonPath("$.firstClickAt").isNotEmpty())
                .andExpect(jsonPath("$.lastClickAt").isNotEmpty());

        mvc.perform(
                        get("/api/v1/links/{id}/analytics/history", activeId)
                                .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.days.length()").value(30));

        String recentJson =
                mvc.perform(
                                get("/api/v1/links/{id}/analytics/recent?limit=2", activeId)
                                        .header("Authorization", "Bearer " + token))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.clicks.length()").value(2))
                        .andExpect(jsonPath("$.clicks[0].referrer").value("https://news.example"))
                        .andExpect(jsonPath("$.clicks[0].userAgent").value("ByteUrlTestAgent/1.0"))
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        assertThat(recentJson).doesNotContain("198.51.100.77").doesNotContain("secret=token123");

        mvc.perform(
                        get("/api/v1/links/{id}/analytics/totals", disabledId)
                                .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalClicks").value(0));

        mvc.perform(
                        get("/api/v1/links/{id}/analytics/totals", activeId)
                                .header("Authorization", "Bearer " + otherToken))
                .andExpect(status().isNotFound());

        List<String> columns =
                jdbc.queryForList(
                        "select column_name from information_schema.columns where table_name = 'click_events'",
                        String.class);
        assertThat(columns)
                .containsExactlyInAnyOrder("id", "link_id", "occurred_at", "referrer", "user_agent")
                .noneMatch(col -> col.contains("ip"));
        assertThat(metrics.counter("byteurl_analytics_recorded_total").count()).isGreaterThan(0);
    }

    @Test
    void boundedQueueDropsOverflowAndPersistsRemainingToPostgres() throws Exception {
        JsonNode created = createLink("https://example.com/overflow");
        UUID linkId = UUID.fromString(created.get("id").asText());

        SimpleMeterRegistry localMetrics = new SimpleMeterRegistry();
        ClickIngestionService smallQueue =
                new ClickIngestionService(
                        repository,
                        new AnalyticsProperties(
                                2, 10, Duration.ofSeconds(10), 365, 5000, "0 15 3 * * *"),
                        localMetrics);
        Instant now = clock.instant();
        smallQueue.publish(
                new ClickEvent(linkId, now, "https://one.test/p", "UA1", "198.51.100.1"));
        smallQueue.publish(
                new ClickEvent(linkId, now, "https://two.test/p", "UA2", "198.51.100.2"));
        smallQueue.publish(
                new ClickEvent(linkId, now, "https://three.test/p", "UA3", "198.51.100.3"));

        assertThat(localMetrics.counter("byteurl_analytics_dropped_total").count()).isEqualTo(1.0);
        assertThat(smallQueue.flush()).isEqualTo(2);
        assertThat(repository.findTotals(linkId).totalClicks()).isEqualTo(2L);
    }

    @Test
    void retentionJobPurgesClicksOlderThan365DaysInBatches() throws Exception {
        JsonNode created = createLink("https://example.com/retention");
        UUID linkId = UUID.fromString(created.get("id").asText());
        Instant now = clock.instant();

        insertClickRow(linkId, now.minus(Duration.ofDays(400)));
        insertClickRow(linkId, now.minus(Duration.ofDays(366)));
        insertClickRow(linkId, now.minus(Duration.ofDays(10)));

        int deleted = retentionJob.purgeExpiredClickEvents();
        assertThat(deleted).isEqualTo(2);
        assertThat(repository.findTotals(linkId).totalClicks()).isEqualTo(1L);
    }

    private void insertClickRow(UUID linkId, Instant occurredAt) {
        jdbc.update(
                "insert into click_events (id, link_id, occurred_at, referrer, user_agent) values (?, ?, ?, null, null)",
                UUID.randomUUID(),
                linkId,
                OffsetDateTime.ofInstant(occurredAt, ZoneOffset.UTC));
    }

    private JsonNode createLink(String url) throws Exception {
        MvcResult result =
                mvc.perform(
                                post("/api/v1/links")
                                        .header("Authorization", "Bearer " + token)
                                        .contentType("application/json")
                                        .content("{\"destinationUrl\":\"" + url + "\"}"))
                        .andExpect(status().isCreated())
                        .andReturn();
        return mapper.readTree(result.getResponse().getContentAsString());
    }

    private UUID addUser(String suffix) {
        UUID id = UUID.randomUUID();
        jdbc.update(
                "insert into users(id,email,password_hash,status,created_at,updated_at) values(?,?,?,'ACTIVE',now(),now())",
                id,
                suffix + "@example.test",
                "not-used");
        return id;
    }

    private String tokenFor(UUID id) {
        return jwtEncoder
                .encode(
                        JwtEncoderParameters.from(
                                JwsHeader.with(MacAlgorithm.HS256).build(),
                                JwtClaimsSet.builder()
                                        .issuer("https://byteurl.test")
                                        .subject(id.toString())
                                        .issuedAt(Instant.parse("2020-01-01T00:00:00Z"))
                                        .expiresAt(Instant.parse("2099-01-01T00:00:00Z"))
                                        .build()))
                .getTokenValue();
    }
}
