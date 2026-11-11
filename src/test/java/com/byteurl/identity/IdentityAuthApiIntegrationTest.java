package com.byteurl.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.core.read.ListAppender;
import com.byteurl.support.IntegrationTest;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class IdentityAuthApiIntegrationTest extends IntegrationTest {
    private static final Pattern TOKEN = Pattern.compile("token=([A-Za-z0-9_-]+)");
    private static final String PASSWORD = "correct horse battery";
    private final List<String> submittedEmailTokens = new ArrayList<>();
    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper mapper;
    @Autowired JdbcTemplate jdbc;
    @Autowired JwtEncoder jwtEncoder;
    @Autowired AccessDeniedHandler problemAccessDeniedHandler;

    @BeforeEach
    void clearData() {
        jdbc.execute("delete from links");
        jdbc.execute("delete from password_reset_tokens");
        jdbc.execute("delete from refresh_tokens");
        jdbc.execute("delete from email_verifications");
        jdbc.execute("delete from users");
    }

    @Test
    void loginErrorsAreIndistinguishableAndPendingCorrectPasswordIsSpecific() throws Exception {
        register("pending@example.com");
        MvcResult pending =
                mockMvc.perform(
                                jsonPost(
                                        "/api/v1/auth/login",
                                        loginJson("pending@example.com", PASSWORD)))
                        .andExpect(status().isForbidden())
                        .andReturn();
        JsonNode pendingBody = problem(pending);
        assertThat(pendingBody.get("code").asText()).isEqualTo("AUTH_EMAIL_NOT_VERIFIED");
        assertThat(pendingBody.get("correlationId").asText()).isNotBlank();
        assertThat(pending.getResponse().getContentType()).isEqualTo("application/problem+json");

        activate("pending@example.com");
        MvcResult wrong =
                mockMvc.perform(
                                jsonPost(
                                        "/api/v1/auth/login",
                                        loginJson("pending@example.com", "wrong password")))
                        .andExpect(status().isUnauthorized())
                        .andReturn();
        MvcResult unknown =
                mockMvc.perform(
                                jsonPost(
                                        "/api/v1/auth/login",
                                        loginJson("nobody@example.com", "wrong password")))
                        .andExpect(status().isUnauthorized())
                        .andReturn();
        JsonNode wrongBody = problem(wrong);
        JsonNode unknownBody = problem(unknown);
        assertThat(wrongBody.get("code").asText()).isEqualTo("AUTH_INVALID_CREDENTIALS");
        assertThat(unknownBody.get("code").asText()).isEqualTo("AUTH_INVALID_CREDENTIALS");
        assertThat(unknownBody.size()).isEqualTo(wrongBody.size());
        assertThat(wrongBody.has("type")).isTrue();
        assertThat(wrongBody.has("title")).isTrue();
        assertThat(wrongBody.has("status")).isTrue();
        assertThat(wrongBody.has("detail")).isTrue();
        assertThat(wrongBody.has("code")).isTrue();
        assertThat(wrongBody.has("correlationId")).isTrue();
        assertThat(wrongBody.get("status").asInt()).isEqualTo(unknownBody.get("status").asInt());
        assertThat(wrongBody.get("detail").asText()).isEqualTo(unknownBody.get("detail").asText());

        jdbc.update("update users set status='DISABLED' where email=?", "pending@example.com");
        MvcResult disabled =
                mockMvc.perform(
                                jsonPost(
                                        "/api/v1/auth/login",
                                        loginJson("pending@example.com", PASSWORD)))
                        .andExpect(status().isUnauthorized())
                        .andReturn();
        assertThat(problem(disabled).get("code").asText()).isEqualTo("AUTH_INVALID_CREDENTIALS");
    }

    @Test
    void loginMeRefreshReuseLogoutAndLogoutAllWorkWithoutPersistingRawTokensOrLoggingSecrets()
            throws Exception {
        String passwordMarker = "NeverLogThis-Password-77";
        Logger root = (Logger) LoggerFactory.getLogger(Logger.ROOT_LOGGER_NAME);
        ListAppender<ch.qos.logback.classic.spi.ILoggingEvent> appender = new ListAppender<>();
        appender.setContext((LoggerContext) LoggerFactory.getILoggerFactory());
        appender.start();
        root.addAppender(appender);
        try {
            register("flow@example.com", passwordMarker);
            activate("flow@example.com");
            JsonNode login =
                    body(
                            mockMvc.perform(
                                            jsonPost(
                                                            "/api/v1/auth/login",
                                                            loginJson(
                                                                    "flow@example.com",
                                                                    passwordMarker))
                                                    .header("User-Agent", "A".repeat(250)))
                                    .andExpect(status().isOk())
                                    .andReturn());
            String access = login.get("accessToken").asText();
            String oldRefresh = login.get("refreshToken").asText();
            assertThat(
                            jdbc.queryForObject(
                                    "select length(user_agent) from refresh_tokens where user_id=(select id from users where email='flow@example.com')",
                                    Integer.class))
                    .isLessThanOrEqualTo(200);
            assertThat(login.get("tokenType").asText()).isEqualTo("Bearer");
            assertThat(login.get("expiresIn").asLong()).isEqualTo(900);
            JsonNode me =
                    body(
                            mockMvc.perform(
                                            get("/api/v1/me")
                                                    .header("Authorization", "Bearer " + access))
                                    .andExpect(status().isOk())
                                    .andReturn());
            assertThat(me.get("email").asText()).isEqualTo("flow@example.com");
            assertThat(me.get("status").asText()).isEqualTo("ACTIVE");
            assertThat(me.get("created_at").asText()).isNotBlank();

            JsonNode rotated =
                    body(
                            mockMvc.perform(
                                            jsonPost(
                                                    "/api/v1/auth/refresh",
                                                    refreshJson(oldRefresh)))
                                    .andExpect(status().isOk())
                                    .andReturn());
            String newest = rotated.get("refreshToken").asText();
            assertThat(newest).isNotEqualTo(oldRefresh);
            mockMvc.perform(jsonPost("/api/v1/auth/refresh", refreshJson(oldRefresh)))
                    .andExpect(status().isUnauthorized())
                    .andExpect(
                            result ->
                                    assertThat(result.getResponse().getContentAsString())
                                            .contains("AUTH_REFRESH_TOKEN_INVALID"));
            mockMvc.perform(jsonPost("/api/v1/auth/refresh", refreshJson(newest)))
                    .andExpect(status().isUnauthorized());
            assertThat(jdbc.queryForList("select token_hash from refresh_tokens", String.class))
                    .doesNotContain(oldRefresh, newest);
            assertThat(countTextOccurrencesInDatabase(oldRefresh)).isZero();
            assertThat(countTextOccurrencesInDatabase(newest)).isZero();

            mockMvc.perform(jsonPost("/api/v1/auth/logout", refreshJson(oldRefresh)))
                    .andExpect(status().isNoContent());
            mockMvc.perform(jsonPost("/api/v1/auth/logout", refreshJson("unknown-token")))
                    .andExpect(status().isNoContent());

            JsonNode secondLogin =
                    body(
                            mockMvc.perform(
                                            jsonPost(
                                                    "/api/v1/auth/login",
                                                    loginJson("flow@example.com", passwordMarker)))
                                    .andExpect(status().isOk())
                                    .andReturn());
            mockMvc.perform(
                            post("/api/v1/auth/logout-all")
                                    .header("Authorization", "Bearer " + access))
                    .andExpect(status().isNoContent());
            mockMvc.perform(
                            jsonPost(
                                    "/api/v1/auth/refresh",
                                    refreshJson(secondLogin.get("refreshToken").asText())))
                    .andExpect(status().isUnauthorized());
            String logs =
                    appender.list.stream()
                            .map(
                                    event ->
                                            event.getFormattedMessage()
                                                    + " "
                                                    + java.util.Arrays.toString(
                                                            event.getArgumentArray())
                                                    + " "
                                                    + (event.getThrowableProxy() == null
                                                            ? ""
                                                            : event.getThrowableProxy()
                                                                    .getMessage()))
                            .reduce("", (a, b) -> a + "\n" + b);
            assertThat(logs)
                    .doesNotContain(
                            passwordMarker,
                            access,
                            oldRefresh,
                            newest,
                            "test-only-byteurl-jwt-secret-32-bytes-minimum");
            submittedEmailTokens.forEach(token -> assertThat(logs).doesNotContain(token));
        } finally {
            root.detachAppender(appender);
            appender.stop();
        }
    }

    @Test
    void accessDeniedHandlerReturnsProblemDetailsAndCorrelationId() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/restricted");
        MockHttpServletResponse response = new MockHttpServletResponse();
        MDC.put("correlationId", "auth-forbidden-test");
        try {
            problemAccessDeniedHandler.handle(
                    request, response, new AccessDeniedException("denied"));
        } finally {
            MDC.remove("correlationId");
        }
        JsonNode body = mapper.readTree(response.getContentAsString());
        assertThat(response.getStatus()).isEqualTo(403);
        assertThat(response.getContentType()).isEqualTo("application/problem+json");
        assertThat(body.get("code").asText()).isEqualTo("AUTH_FORBIDDEN");
        assertThat(body.get("correlationId").asText()).isEqualTo("auth-forbidden-test");
    }

    @Test
    void meReturnsProblemDetailsForMissingExpiredAndTamperedTokens() throws Exception {
        register("me@example.com");
        activate("me@example.com");
        JsonNode login =
                body(
                        mockMvc.perform(
                                        jsonPost(
                                                "/api/v1/auth/login",
                                                loginJson("me@example.com", PASSWORD)))
                                .andReturn());
        String valid = login.get("accessToken").asText();
        assertProblem401(mockMvc.perform(get("/api/v1/me")));
        String expired =
                jwtEncoder
                        .encode(
                                JwtEncoderParameters.from(
                                        JwsHeader.with(MacAlgorithm.HS256)
                                                .keyId("byteurl-hs256-v1")
                                                .build(),
                                        JwtClaimsSet.builder()
                                                .issuer("https://byteurl.test")
                                                .subject(UUID.randomUUID().toString())
                                                .issuedAt(Instant.parse("2020-01-01T00:00:00Z"))
                                                .expiresAt(Instant.parse("2020-01-01T00:01:00Z"))
                                                .id("expired")
                                                .build()))
                        .getTokenValue();
        assertProblem401(
                mockMvc.perform(get("/api/v1/me").header("Authorization", "Bearer " + expired)));
        int signatureStart = valid.lastIndexOf('.') + 1;
        String tampered =
                valid.substring(0, signatureStart)
                        + (valid.charAt(signatureStart) == 'a' ? 'b' : 'a')
                        + valid.substring(signatureStart + 1);
        assertProblem401(
                mockMvc.perform(get("/api/v1/me").header("Authorization", "Bearer " + tampered)));
    }

    @Test
    void simultaneousRefreshConsumesOneTokenAndRevokesTheFamily() throws Exception {
        register("parallel@example.com");
        activate("parallel@example.com");
        JsonNode login =
                body(
                        mockMvc.perform(
                                        jsonPost(
                                                "/api/v1/auth/login",
                                                loginJson("parallel@example.com", PASSWORD)))
                                .andReturn());
        String old = login.get("refreshToken").asText();
        UUID family =
                jdbc.queryForObject(
                        "select family_id from refresh_tokens where user_id=(select id from users where email=?) limit 1",
                        UUID.class,
                        "parallel@example.com");
        CyclicBarrier gate = new CyclicBarrier(2);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var one =
                    executor.submit(
                            () -> {
                                gate.await();
                                return mockMvc.perform(
                                                jsonPost("/api/v1/auth/refresh", refreshJson(old)))
                                        .andReturn()
                                        .getResponse()
                                        .getStatus();
                            });
            var two =
                    executor.submit(
                            () -> {
                                gate.await();
                                return mockMvc.perform(
                                                jsonPost("/api/v1/auth/refresh", refreshJson(old)))
                                        .andReturn()
                                        .getResponse()
                                        .getStatus();
                            });
            List<Integer> statuses = List.of(one.get(), two.get()).stream().sorted().toList();
            assertThat(statuses).containsExactly(200, 401);
        }
        assertThat(
                        jdbc.queryForObject(
                                "select count(*) from refresh_tokens where family_id=? and revoked_at is not null",
                                Integer.class,
                                family))
                .isGreaterThanOrEqualTo(2);
        String active =
                jdbc.queryForObject(
                        "select token_hash from refresh_tokens where family_id=? order by created_at desc limit 1",
                        String.class,
                        family);
        assertThat(
                        jdbc.queryForObject(
                                "select revoked_at is not null from refresh_tokens where token_hash=?",
                                Boolean.class,
                                active))
                .isTrue();
        MvcResult replay =
                mockMvc.perform(jsonPost("/api/v1/auth/refresh", refreshJson(old))).andReturn();
        assertThat(replay.getResponse().getStatus()).isEqualTo(401);
    }

    private void register(String email) throws Exception {
        register(email, PASSWORD);
    }

    private void register(String email, String password) throws Exception {
        mockMvc.perform(jsonPost("/api/v1/auth/register", loginJson(email, password)))
                .andExpect(status().isAccepted());
    }

    private void activate(String email) throws Exception {
        String message = latestMail(email);
        Matcher matcher = TOKEN.matcher(message);
        assertThat(matcher.find()).isTrue();
        submittedEmailTokens.add(matcher.group(1));
        mockMvc.perform(
                        jsonPost(
                                "/api/v1/auth/verify-email",
                                "{\"token\":\"" + matcher.group(1) + "\"}"))
                .andExpect(status().isNoContent());
    }

    private String latestMail(String email) throws Exception {
        HttpClient client = HttpClient.newHttpClient();
        for (int i = 0; i < 30; i++) {
            var response =
                    client.send(
                            HttpRequest.newBuilder(
                                            URI.create(
                                                    "http://"
                                                            + MAILPIT.getHost()
                                                            + ":"
                                                            + MAILPIT.getMappedPort(8025)
                                                            + "/api/v1/messages"))
                                    .GET()
                                    .build(),
                            HttpResponse.BodyHandlers.ofString());
            JsonNode messages = mapper.readTree(response.body()).path("messages");
            for (JsonNode summary : messages) {
                if (summary.toString().contains(email)) {
                    String id = summary.path("ID").asText(summary.path("id").asText());
                    return client.send(
                                    HttpRequest.newBuilder(
                                                    URI.create(
                                                            "http://"
                                                                    + MAILPIT.getHost()
                                                                    + ":"
                                                                    + MAILPIT.getMappedPort(8025)
                                                                    + "/api/v1/message/"
                                                                    + id))
                                            .GET()
                                            .build(),
                                    HttpResponse.BodyHandlers.ofString())
                            .body();
                }
            }
            Thread.sleep(100);
        }
        throw new AssertionError("Mailpit did not receive verification email for " + email);
    }

    private MockHttpServletRequestBuilder jsonPost(String path, String body) {
        return post(path).contentType("application/json").content(body);
    }

    private static String loginJson(String email, String password) {
        return "{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}";
    }

    private static String refreshJson(String token) {
        return "{\"refreshToken\":\"" + token + "\"}";
    }

    private JsonNode body(MvcResult result) throws Exception {
        return mapper.readTree(result.getResponse().getContentAsString());
    }

    private JsonNode problem(MvcResult result) throws Exception {
        return body(result);
    }

    private int countTextOccurrencesInDatabase(String value) {
        int count = 0;
        List<java.util.Map<String, Object>> columns =
                jdbc.queryForList(
                        "select table_name, column_name from information_schema.columns "
                                + "where table_schema='public' and data_type in ('text','character varying','character')");
        for (var column : columns) {
            String table = column.get("table_name").toString();
            String name = column.get("column_name").toString();
            count +=
                    jdbc.queryForObject(
                            "select count(*) from \""
                                    + table
                                    + "\" where position(? in \""
                                    + name
                                    + "\") > 0",
                            Integer.class,
                            value);
        }
        return count;
    }

    private void assertProblem401(org.springframework.test.web.servlet.ResultActions action)
            throws Exception {
        MvcResult result = action.andExpect(status().isUnauthorized()).andReturn();
        JsonNode body = problem(result);
        assertThat(body.get("code").asText()).isEqualTo("AUTH_UNAUTHENTICATED");
        assertThat(body.get("correlationId").asText()).isNotBlank();
        assertThat(result.getResponse().getContentType()).isEqualTo("application/problem+json");
    }
}
