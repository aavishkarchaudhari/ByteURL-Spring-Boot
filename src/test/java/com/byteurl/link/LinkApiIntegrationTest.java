package com.byteurl.link;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.byteurl.shared.rate_limit.RateLimiter;
import com.byteurl.support.IntegrationTest;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest
@AutoConfigureMockMvc
class LinkApiIntegrationTest extends IntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired JwtEncoder jwtEncoder;
    @Autowired RateLimiter rateLimiter;
    @Autowired ObjectMapper mapper;
    private UUID owner;
    private UUID other;
    private String token;

    @BeforeEach
    void setUp() {
        jdbc.update("delete from links");
        jdbc.update("delete from password_reset_tokens");
        jdbc.update("delete from refresh_tokens");
        jdbc.update("delete from email_verifications");
        jdbc.update("delete from users");
        owner = addUser("owner");
        other = addUser("other");
        token = token(owner);
    }

    @Test
    void createsGetsPatchesAndSoftDeletes() throws Exception {
        MvcResult createResult =
                mvc.perform(
                                post("/api/v1/links")
                                        .header("Authorization", bearer())
                                        .contentType("application/json")
                                        .content(
                                                "{\"destinationUrl\":\" HTTPS://EXAMPLE.COM:443/a?q=1#x \",\"title\":\"Example\"}"))
                        .andExpect(status().isCreated())
                        .andReturn();
        JsonNode created = json(createResult);
        UUID id = UUID.fromString(created.get("id").asText());
        String code = created.get("code").asText();
        assertThat(created.get("destinationUrl").asText()).isEqualTo("https://example.com/a?q=1#x");
        assertThat(created.get("shortUrl").asText()).endsWith("/" + code);
        assertThat(createResult.getResponse().getHeader("Location"))
                .isEqualTo(created.get("shortUrl").asText());
        assertThat(
                        mvc.perform(get("/api/v1/links/{id}", id).header("Authorization", bearer()))
                                .andExpect(status().isOk())
                                .andReturn()
                                .getResponse()
                                .getContentAsString())
                .contains("Example");
        JsonNode patched =
                json(
                        mvc.perform(
                                        patch("/api/v1/links/{id}", id)
                                                .header("Authorization", bearer())
                                                .contentType("application/json")
                                                .content(
                                                        "{\"destinationUrl\":\"https://example.com/updated\",\"title\":null,\"status\":\"DISABLED\",\"expiresAt\":null}"))
                                .andExpect(status().isOk())
                                .andReturn());
        assertThat(patched.get("title").isNull()).isTrue();
        assertThat(patched.get("status").asText()).isEqualTo("DISABLED");
        assertThat(patched.get("destinationUrl").asText()).isEqualTo("https://example.com/updated");
        assertThat(patched.get("code").asText()).isEqualTo(code);
        mvc.perform(delete("/api/v1/links/{id}", id).header("Authorization", bearer()))
                .andExpect(status().isNoContent());
        mvc.perform(delete("/api/v1/links/{id}", id).header("Authorization", bearer()))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/v1/links/{id}", id).header("Authorization", bearer()))
                .andExpect(status().isNotFound());
        assertThat(
                        jdbc.queryForObject(
                                "select count(*) from links where code=? and deleted_at is not null",
                                Integer.class,
                                code))
                .isEqualTo(1);
    }

    @Test
    void scopesAllOperationsAndRequiresAuthentication() throws Exception {
        JsonNode created = create("https://example.com/a", bearer());
        UUID id = UUID.fromString(created.get("id").asText());
        String otherToken = token(other);
        mvc.perform(get("/api/v1/links/{id}", id).header("Authorization", "Bearer " + otherToken))
                .andExpect(status().isNotFound());
        mvc.perform(
                        patch("/api/v1/links/{id}", id)
                                .header("Authorization", "Bearer " + otherToken)
                                .contentType("application/json")
                                .content("{\"title\":\"x\"}"))
                .andExpect(status().isNotFound());
        mvc.perform(
                        delete("/api/v1/links/{id}", id)
                                .header("Authorization", "Bearer " + otherToken))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/links")).andExpect(status().isUnauthorized());
    }

    @Test
    void reportsValidationDetailsExpiryAndImmutableCode() throws Exception {
        JsonNode invalid =
                problem(
                        mvc.perform(
                                        post("/api/v1/links")
                                                .header("Authorization", bearer())
                                                .contentType("application/json")
                                                .content(
                                                        "{\"destinationUrl\":\"javascript:alert(1)\"}"))
                                .andExpect(status().isBadRequest())
                                .andReturn());
        assertThat(invalid.get("code").asText()).isEqualTo("LINK_URL_INVALID");
        assertThat(invalid.get("fieldErrors").toString()).contains("destinationUrl");
        mvc.perform(
                        post("/api/v1/links")
                                .header("Authorization", bearer())
                                .contentType("application/json")
                                .content(
                                        "{\"destinationUrl\":\"https://example.com\",\"expiresAt\":\"2000-01-01T00:00:00Z\"}"))
                .andExpect(status().isBadRequest());
        JsonNode created = create("https://example.com/a", bearer());
        mvc.perform(
                        patch("/api/v1/links/{id}", created.get("id").asText())
                                .header("Authorization", bearer())
                                .contentType("application/json")
                                .content("{\"code\":\"changed\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void paginatesFiltersAndWhitelistsSort() throws Exception {
        create("https://example.com/alpha", bearer(), "Alpha title");
        create("https://example.com/beta", bearer(), "Beta title");
        JsonNode filtered =
                json(
                        mvc.perform(
                                        get("/api/v1/links?q=ALPHA&size=1&page=0&sortBy=createdAt&direction=desc")
                                                .header("Authorization", bearer()))
                                .andExpect(status().isOk())
                                .andReturn());
        assertThat(filtered.get("totalElements").asLong()).isEqualTo(1);
        assertThat(filtered.at("/content/0/title").asText()).isEqualTo("Alpha title");
        mvc.perform(get("/api/v1/links?size=51").header("Authorization", bearer()))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/links?sortBy=destinationUrl").header("Authorization", bearer()))
                .andExpect(status().isBadRequest());
        JsonNode disabled = create("https://example.com/disabled", bearer());
        mvc.perform(
                patch("/api/v1/links/{id}", disabled.get("id").asText())
                        .header("Authorization", bearer())
                        .contentType("application/json")
                        .content("{\"status\":\"DISABLED\"}"));
        JsonNode byStatus =
                json(
                        mvc.perform(
                                        get("/api/v1/links?status=DISABLED")
                                                .header("Authorization", bearer()))
                                .andExpect(status().isOk())
                                .andReturn());
        assertThat(byStatus.get("totalElements").asLong()).isEqualTo(1);
    }

    @Test
    void listsWithoutQueryWithBlankQueryAndEscapesLikeWildcardsLiterally() throws Exception {
        create("https://example.com/100-pct", bearer(), "100% Real_Item");
        create("https://example.com/other", bearer(), "RealXItem");

        // Absent, empty, and whitespace-only q must skip the search predicate on real PostgreSQL.
        for (String path :
                new String[] {"/api/v1/links", "/api/v1/links?q=", "/api/v1/links?q=   "}) {
            JsonNode all =
                    json(
                            mvc.perform(get(path).header("Authorization", bearer()))
                                    .andExpect(status().isOk())
                                    .andReturn());
            assertThat(all.get("totalElements").asLong()).isEqualTo(2);
        }

        JsonNode literalPercent =
                json(
                        mvc.perform(
                                        get("/api/v1/links")
                                                .param("q", "100%")
                                                .header("Authorization", bearer()))
                                .andExpect(status().isOk())
                                .andReturn());
        assertThat(literalPercent.get("totalElements").asLong()).isEqualTo(1);
        assertThat(literalPercent.at("/content/0/title").asText()).isEqualTo("100% Real_Item");

        JsonNode literalUnderscore =
                json(
                        mvc.perform(
                                        get("/api/v1/links")
                                                .param("q", "Real_Item")
                                                .header("Authorization", bearer()))
                                .andExpect(status().isOk())
                                .andReturn());
        assertThat(literalUnderscore.get("totalElements").asLong()).isEqualTo(1);
        assertThat(literalUnderscore.at("/content/0/title").asText()).isEqualTo("100% Real_Item");

        JsonNode literalBackslash =
                json(
                        mvc.perform(
                                        get("/api/v1/links")
                                                .param("q", "\\")
                                                .header("Authorization", bearer()))
                                .andExpect(status().isOk())
                                .andReturn());
        assertThat(literalBackslash.get("totalElements").asLong()).isZero();
    }

    @Test
    void softDeletedCodesStayReservedAndFiftyConcurrentCreatesAreUnique() throws Exception {
        JsonNode first = create("https://example.com/first", bearer());
        String deletedCode = first.get("code").asText();
        mvc.perform(
                        delete("/api/v1/links/{id}", first.get("id").asText())
                                .header("Authorization", bearer()))
                .andExpect(status().isNoContent());
        assertThat(create("https://example.com/next", bearer()).get("code").asText())
                .isNotEqualTo(deletedCode);
        try (var executor = java.util.concurrent.Executors.newFixedThreadPool(10)) {
            var jobs =
                    java.util.stream.IntStream.range(0, 50)
                            .mapToObj(
                                    index ->
                                            executor.submit(
                                                    () ->
                                                            create(
                                                                            "https://example.com/p"
                                                                                    + index,
                                                                            bearer())
                                                                    .get("code")
                                                                    .asText()))
                            .toList();
            java.util.List<String> codes = new java.util.ArrayList<>();
            for (var job : jobs) codes.add(job.get());
            assertThat(codes).hasSize(50).doesNotHaveDuplicates();
        }
    }

    @Test
    void userLinkCapReturnsConflict() throws Exception {
        jdbc.update("update links set deleted_at=now() where user_id=?", owner);
        // The configured cap is 500; prefill it inside the shared PostgreSQL database.
        for (int i = 0; i < 500; i++) {
            jdbc.update(
                    "insert into links(id,user_id,code,destination_url,status,created_at,updated_at) values(?,?,?,?,?,now(),now())",
                    UUID.randomUUID(),
                    owner,
                    "prefill" + i,
                    "https://example.com",
                    "ACTIVE");
        }
        JsonNode limit =
                problem(
                        mvc.perform(
                                        post("/api/v1/links")
                                                .header("Authorization", bearer())
                                                .contentType("application/json")
                                                .content(
                                                        "{\"destinationUrl\":\"https://example.com/new\"}"))
                                .andExpect(status().isConflict())
                                .andReturn());
        assertThat(limit.get("code").asText()).isEqualTo("LINK_LIMIT_REACHED");
    }

    @Test
    void mutationRateLimitReturns429AndRetryAfter() throws Exception {
        for (int i = 0; i < 59; i++) rateLimiter.check("link-mutation", owner.toString());
        MvcResult sixtieth =
                mvc.perform(
                                post("/api/v1/links")
                                        .header("Authorization", bearer())
                                        .contentType("application/json")
                                        .content(
                                                "{\"destinationUrl\":\"https://example.com/rate-60\"}"))
                        .andExpect(status().isCreated())
                        .andReturn();
        assertThat(json(sixtieth).get("code").asText()).isNotBlank();
        MvcResult limited =
                mvc.perform(
                                post("/api/v1/links")
                                        .header("Authorization", bearer())
                                        .contentType("application/json")
                                        .content(
                                                "{\"destinationUrl\":\"https://example.com/rate-61\"}"))
                        .andExpect(status().isTooManyRequests())
                        .andReturn();
        assertThat(limited.getResponse().getHeader("Retry-After")).isNotBlank();
        assertThat(problem(limited).get("code").asText()).isEqualTo("AUTH_RATE_LIMITED");
    }

    private JsonNode create(String url, String auth) throws Exception {
        return create(url, auth, null);
    }

    private JsonNode create(String url, String auth, String title) throws Exception {
        String body =
                "{\"destinationUrl\":\""
                        + url
                        + "\""
                        + (title == null ? "" : ",\"title\":\"" + title + "\"")
                        + "}";
        return json(
                mvc.perform(
                                post("/api/v1/links")
                                        .header("Authorization", auth)
                                        .contentType("application/json")
                                        .content(body))
                        .andExpect(status().isCreated())
                        .andReturn());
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

    private String token(UUID id) {
        Instant issuedAt = Instant.parse("2020-01-01T00:00:00Z");
        return jwtEncoder
                .encode(
                        JwtEncoderParameters.from(
                                JwsHeader.with(MacAlgorithm.HS256).build(),
                                JwtClaimsSet.builder()
                                        .issuer("https://byteurl.test")
                                        .subject(id.toString())
                                        .issuedAt(issuedAt)
                                        .expiresAt(Instant.parse("2099-01-01T00:00:00Z"))
                                        .build()))
                .getTokenValue();
    }

    private String bearer() {
        return "Bearer " + token;
    }

    private JsonNode json(MvcResult result) throws Exception {
        return mapper.readTree(result.getResponse().getContentAsString());
    }

    private JsonNode problem(MvcResult result) throws Exception {
        return json(result);
    }
}
