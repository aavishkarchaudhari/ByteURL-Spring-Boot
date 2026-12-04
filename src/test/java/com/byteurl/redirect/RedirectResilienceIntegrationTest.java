package com.byteurl.redirect;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.byteurl.support.IntegrationTest;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.containers.GenericContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class RedirectResilienceIntegrationTest extends IntegrationTest {

    private static final GenericContainer<?> DEDICATED_REDIS =
            new GenericContainer<>("redis:8").withExposedPorts(6379);

    static {
        DEDICATED_REDIS.start();
    }

    @DynamicPropertySource
    static void overrideRedis(DynamicPropertyRegistry registry) {
        registry.add(
                "spring.data.redis.url",
                () ->
                        "redis://"
                                + DEDICATED_REDIS.getHost()
                                + ":"
                                + DEDICATED_REDIS.getFirstMappedPort());
    }

    @Autowired private MockMvc mvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private JwtEncoder jwtEncoder;
    @Autowired private ObjectMapper mapper;
    @Autowired private MeterRegistry metrics;

    @Test
    void fallsBackToDatabaseWhenRedisStopsAndSurvivesThrowingClickHook() throws Exception {
        jdbc.update("delete from links");
        jdbc.update("delete from users");
        UUID owner = UUID.randomUUID();
        jdbc.update(
                "insert into users(id,email,password_hash,status,created_at,updated_at) values(?,?,?,'ACTIVE',now(),now())",
                owner,
                "resilience@example.test",
                "not-used");

        String token =
                jwtEncoder
                        .encode(
                                JwtEncoderParameters.from(
                                        JwsHeader.with(MacAlgorithm.HS256).build(),
                                        JwtClaimsSet.builder()
                                                .issuer("https://byteurl.test")
                                                .subject(owner.toString())
                                                .issuedAt(Instant.parse("2020-01-01T00:00:00Z"))
                                                .expiresAt(Instant.parse("2099-01-01T00:00:00Z"))
                                                .build()))
                        .getTokenValue();

        MvcResult createdResult =
                mvc.perform(
                                post("/api/v1/links")
                                        .header("Authorization", "Bearer " + token)
                                        .contentType("application/json")
                                        .content(
                                                "{\"destinationUrl\":\"https://example.com/resilient\"}"))
                        .andExpect(status().isCreated())
                        .andReturn();
        JsonNode created = mapper.readTree(createdResult.getResponse().getContentAsString());
        String code = created.get("code").asText();

        DEDICATED_REDIS.stop();

        double errorsBefore = metrics.counter("byteurl_redirect_cache_errors_total").count();
        double clickErrorsBefore = metrics.counter("byteurl_redirect_click_errors_total").count();

        mvc.perform(get("/" + code))
                .andExpect(status().isFound())
                .andExpect(header().string(HttpHeaders.LOCATION, "https://example.com/resilient"))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"));

        assertThat(metrics.counter("byteurl_redirect_cache_errors_total").count())
                .isGreaterThan(errorsBefore);
        assertThat(metrics.counter("byteurl_redirect_click_errors_total").count())
                .isGreaterThan(clickErrorsBefore);
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class ThrowingClickPublisherConfig {
        @Bean
        @Primary
        ClickEventPublisher throwingClickEventPublisher() {
            return event -> {
                throw new IllegalStateException("simulated analytics outage");
            };
        }
    }
}
