package com.byteurl.redirect;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.byteurl.support.IntegrationTest;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.persistence.EntityManagerFactory;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = "spring.jpa.properties.hibernate.generate_statistics=true")
class RedirectIntegrationTest extends IntegrationTest {

    @Autowired private MockMvc mvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private JwtEncoder jwtEncoder;
    @Autowired private ObjectMapper mapper;
    @Autowired private StringRedisTemplate redis;
    @Autowired private EntityManagerFactory entityManagerFactory;
    @Autowired private MeterRegistry metrics;

    private UUID owner;
    private String token;

    @BeforeEach
    void setUp() {
        jdbc.update("delete from links");
        jdbc.update("delete from password_reset_tokens");
        jdbc.update("delete from refresh_tokens");
        jdbc.update("delete from email_verifications");
        jdbc.update("delete from users");
        owner = addUser("redirect-owner");
        token = tokenFor(owner);
    }

    @Test
    void cachesAfterFirstLookupInvalidatesOnUpdateDisableDeleteAndNegativeEntry() throws Exception {
        JsonNode created = createLink("https://example.com/v1");
        UUID id = UUID.fromString(created.get("id").asText());
        String code = created.get("code").asText();

        Statistics stats = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        stats.clear();

        mvc.perform(get("/" + code))
                .andExpect(status().isFound())
                .andExpect(header().string(HttpHeaders.LOCATION, "https://example.com/v1"))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"));
        assertThat(stats.getPrepareStatementCount()).isPositive();
        assertThat(redis.opsForValue().get(RedirectCache.redisKey(code)))
                .contains("https://example.com/v1");

        stats.clear();
        mvc.perform(get("/" + code))
                .andExpect(status().isFound())
                .andExpect(header().string(HttpHeaders.LOCATION, "https://example.com/v1"));
        assertThat(stats.getPrepareStatementCount()).isZero();

        mvc.perform(
                        patch("/api/v1/links/{id}", id)
                                .header("Authorization", "Bearer " + token)
                                .contentType("application/json")
                                .content("{\"destinationUrl\":\"https://example.com/v2\"}"))
                .andExpect(status().isOk());

        mvc.perform(get("/" + code))
                .andExpect(status().isFound())
                .andExpect(header().string(HttpHeaders.LOCATION, "https://example.com/v2"));

        mvc.perform(
                        patch("/api/v1/links/{id}", id)
                                .header("Authorization", "Bearer " + token)
                                .contentType("application/json")
                                .content("{\"status\":\"DISABLED\"}"))
                .andExpect(status().isOk());

        mvc.perform(get("/" + code))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("LINK_NOT_FOUND"));

        mvc.perform(
                        patch("/api/v1/links/{id}", id)
                                .header("Authorization", "Bearer " + token)
                                .contentType("application/json")
                                .content("{\"status\":\"ACTIVE\"}"))
                .andExpect(status().isOk());

        mvc.perform(get("/" + code))
                .andExpect(status().isFound())
                .andExpect(header().string(HttpHeaders.LOCATION, "https://example.com/v2"));

        mvc.perform(delete("/api/v1/links/{id}", id).header("Authorization", "Bearer " + token))
                .andExpect(status().isNoContent());

        mvc.perform(get("/" + code))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("LINK_NOT_FOUND"));
    }

    @Test
    void negativeCachedCodeWorksImmediatelyAfterLinkIsCreatedWithThatCode() throws Exception {
        String preRequestedCode = "AliasPreReq1";
        mvc.perform(get("/" + preRequestedCode))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("LINK_NOT_FOUND"));

        assertThat(redis.opsForValue().get(RedirectCache.redisKey(preRequestedCode))).isNotNull();

        // Simulate creating a link whose code matches the previously requested negative entry.
        UUID id = UUID.randomUUID();
        jdbc.update(
                "insert into links(id,user_id,code,destination_url,status,created_at,updated_at) values(?,?,?,?,?,now(),now())",
                id,
                owner,
                preRequestedCode,
                "https://example.com/alias-created",
                "ACTIVE");
        mvc.perform(
                        patch("/api/v1/links/{id}", id)
                                .header("Authorization", "Bearer " + token)
                                .contentType("application/json")
                                .content("{\"title\":\"Activated\"}"))
                .andExpect(status().isOk());

        mvc.perform(get("/" + preRequestedCode))
                .andExpect(status().isFound())
                .andExpect(
                        header().string(HttpHeaders.LOCATION, "https://example.com/alias-created"));
        assertThat(metrics.counter("byteurl_redirect_total", "result", "redirect").count())
                .isPositive();
    }

    @Test
    void otherRootRoutesKeepWorking() throws Exception {
        mvc.perform(get("/actuator/health")).andExpect(status().isOk());
        mvc.perform(get("/v3/api-docs")).andExpect(status().isOk());
        mvc.perform(get("/swagger-ui.html"))
                .andExpect(
                        result -> assertThat(result.getResponse().getStatus()).isBetween(200, 399));
        mvc.perform(get("/api/v1/links")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/links?q=smoke").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
        mvc.perform(get("/favicon.ico")).andExpect(status().isNotFound());
        mvc.perform(get("/robots.txt")).andExpect(status().isNotFound());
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
