package com.byteurl.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.core.read.ListAppender;
import com.byteurl.identity.application.VerificationTokenService;
import com.byteurl.support.IntegrationTest;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class IdentityPasswordResetIntegrationTest extends IntegrationTest {

    private static final Pattern TOKEN = Pattern.compile("token=([A-Za-z0-9_-]+)");
    private static final String ORIGINAL_PASSWORD = "correct horse battery";
    private final HttpClient mailpitClient = HttpClient.newHttpClient();

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private ObjectMapper mapper;
    @Autowired private Clock clock;

    @BeforeEach
    void clearData() {
        jdbc.execute("delete from password_reset_tokens");
        jdbc.execute("delete from refresh_tokens");
        jdbc.execute("delete from email_verifications");
        jdbc.execute("delete from users");
    }

    @Test
    void forgotPasswordIsGenericAndOnlyActiveAccountsReceiveOneEmail() throws Exception {
        String suffix = UUID.randomUUID().toString();
        String activeEmail = "active-" + suffix + "@example.com";
        String pendingEmail = "pending-" + suffix + "@example.com";
        String disabledEmail = "disabled-" + suffix + "@example.com";
        insertUser(activeEmail, "ACTIVE");
        insertUser(pendingEmail, "PENDING_VERIFICATION");
        insertUser(disabledEmail, "DISABLED");

        List<MvcResult> results =
                List.of(
                        forgot(activeEmail, "198.51.100.21"),
                        forgot("missing-" + suffix + "@example.com", "198.51.100.22"),
                        forgot(pendingEmail, "198.51.100.23"),
                        forgot(disabledEmail, "198.51.100.24"));
        for (MvcResult result : results) {
            assertThat(result.getResponse().getStatus()).isEqualTo(202);
            assertThat(result.getResponse().getContentAsString()).isEmpty();
        }

        assertThat(jdbc.queryForObject("select count(*) from password_reset_tokens", Integer.class))
                .isEqualTo(1);
        String activeMessage = messageFor(activeEmail);
        assertThat(activeMessage).contains("reset-password?token=");
        assertThat(messageExistsFor(pendingEmail)).isFalse();
        assertThat(messageExistsFor(disabledEmail)).isFalse();
        assertThat(jdbc.queryForObject("select count(*) from password_reset_tokens", Integer.class))
                .isEqualTo(1);

        MvcResult cooldown = forgot(activeEmail, "198.51.100.25");
        assertThat(cooldown.getResponse().getStatus()).isEqualTo(202);
        assertThat(jdbc.queryForObject("select count(*) from password_reset_tokens", Integer.class))
                .isEqualTo(1);
    }

    @Test
    void resetValidatesBeforeConsumeRevokesSessionsAndSendsSecurityNotice() throws Exception {
        String email = "reset-" + UUID.randomUUID() + "@example.com";
        String originalPassword = "Original-Passphrase-42";
        String newPassword = "Replacement-Passphrase-73";
        registerAndVerify(email, originalPassword);
        JsonNode login =
                body(
                        mockMvc.perform(
                                        postJson(
                                                        "/api/v1/auth/login",
                                                        loginJson(email, originalPassword))
                                                .with(remoteAddress("198.51.100.31")))
                                .andExpect(status().isOk())
                                .andReturn());
        String refreshToken = login.get("refreshToken").asText();

        mockMvc.perform(
                        postJson("/api/v1/auth/forgot-password", emailJson(email))
                                .with(remoteAddress("198.51.100.32")))
                .andExpect(status().isAccepted());
        String resetEmail = messageFor(email, "Reset your ByteURL password");
        String resetToken = extractToken(resetEmail);
        UUID userId = userId(email);
        byte[] storedHash =
                jdbc.queryForObject(
                        "select token_hash from password_reset_tokens where user_id=?",
                        byte[].class,
                        userId);
        assertThat(storedHash).containsExactly(VerificationTokenService.hash(resetToken));

        String invalidToken = "invalid-" + UUID.randomUUID().toString().replace("-", "");
        String expiredToken = VerificationTokenService.generate();
        jdbc.update(
                "insert into password_reset_tokens(user_id, token_hash, expires_at, created_at) values (?, ?, ?, ?)",
                userId,
                VerificationTokenService.hash(expiredToken),
                Timestamp.from(clock.instant().minusSeconds(1)),
                Timestamp.from(clock.instant().minusSeconds(120)));
        List<JsonNode> failures =
                List.of(
                        resetProblem(resetToken.substring(0, resetToken.length() - 1) + "x"),
                        resetProblem(invalidToken),
                        resetProblem(expiredToken));
        assertThat(failures)
                .allSatisfy(
                        problem ->
                                assertThat(problem.get("code").asText())
                                        .isEqualTo("AUTH_RESET_TOKEN_INVALID"));
        assertThat(failures.stream().map(problem -> problem.get("detail").asText()).distinct())
                .hasSize(1);

        MvcResult weakPassword =
                mockMvc.perform(
                                postJson(
                                                "/api/v1/auth/reset-password",
                                                resetJson(resetToken, "short"))
                                        .with(remoteAddress("198.51.100.33")))
                        .andExpect(status().isBadRequest())
                        .andReturn();
        JsonNode weakProblem = mapper.readTree(weakPassword.getResponse().getContentAsString());
        assertThat(weakProblem.get("fieldErrors").toString()).contains("newPassword");
        assertThat(
                        jdbc.queryForObject(
                                "select used_at is null from password_reset_tokens where token_hash=?",
                                Boolean.class,
                                storedHash))
                .isTrue();

        Logger root = (Logger) LoggerFactory.getLogger(Logger.ROOT_LOGGER_NAME);
        ListAppender<ch.qos.logback.classic.spi.ILoggingEvent> appender = new ListAppender<>();
        appender.setContext((LoggerContext) LoggerFactory.getILoggerFactory());
        appender.start();
        root.addAppender(appender);
        try {
            mockMvc.perform(
                            postJson(
                                            "/api/v1/auth/reset-password",
                                            resetJson(resetToken, newPassword))
                                    .with(remoteAddress("198.51.100.34")))
                    .andExpect(status().isNoContent());
            mockMvc.perform(
                            postJson(
                                            "/api/v1/auth/reset-password",
                                            resetJson(resetToken, newPassword))
                                    .with(remoteAddress("198.51.100.35")))
                    .andExpect(status().isBadRequest())
                    .andExpect(
                            result ->
                                    assertThat(result.getResponse().getContentAsString())
                                            .contains("AUTH_RESET_TOKEN_INVALID"));
            mockMvc.perform(
                            postJson("/api/v1/auth/login", loginJson(email, originalPassword))
                                    .with(remoteAddress("198.51.100.36")))
                    .andExpect(status().isUnauthorized());
            mockMvc.perform(
                            postJson("/api/v1/auth/login", loginJson(email, newPassword))
                                    .with(remoteAddress("198.51.100.37")))
                    .andExpect(status().isOk());
            mockMvc.perform(
                            postJson(
                                            "/api/v1/auth/refresh",
                                            "{\"refreshToken\":\"" + refreshToken + "\"}")
                                    .with(remoteAddress("198.51.100.38")))
                    .andExpect(status().isUnauthorized());
        } finally {
            root.detachAppender(appender);
            appender.stop();
        }

        String changedNotice = messageFor(email, "Your ByteURL password was changed");
        assertThat(changedNotice).contains("If this was not you").doesNotContain("href=");
        assertThat(jdbc.queryForObject("select status from users where id=?", String.class, userId))
                .isEqualTo("ACTIVE");
        assertThat(countTextOccurrencesInDatabase(resetToken)).isZero();
        String logs =
                appender.list.stream()
                        .map(event -> event.getFormattedMessage())
                        .reduce("", (left, right) -> left + "\n" + right);
        assertThat(logs).doesNotContain(resetToken, originalPassword, newPassword, refreshToken);
    }

    @Test
    void resetTokenCanOnlyBeConsumedByOneConcurrentRequest() throws Exception {
        String email = "parallel-reset-" + UUID.randomUUID() + "@example.com";
        insertUser(email, "ACTIVE");
        mockMvc.perform(
                        postJson("/api/v1/auth/forgot-password", emailJson(email))
                                .with(remoteAddress("198.51.100.41")))
                .andExpect(status().isAccepted());
        String token = extractToken(messageFor(email, "Reset your ByteURL password"));

        CyclicBarrier start = new CyclicBarrier(2);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> concurrentReset(start, token, "198.51.100.42"));
            var second = executor.submit(() -> concurrentReset(start, token, "198.51.100.43"));
            List<Integer> statuses = List.of(first.get(), second.get()).stream().sorted().toList();
            assertThat(statuses).containsExactly(204, 400);
        }
        assertThat(
                        jdbc.queryForObject(
                                "select count(*) from password_reset_tokens where user_id=? and used_at is not null",
                                Integer.class,
                                userId(email)))
                .isEqualTo(1);
    }

    @Test
    void forgotAndResetPoliciesReturnRetryAfterWhenExhausted() throws Exception {
        String suffix = UUID.randomUUID().toString();
        for (int attempt = 0; attempt < 5; attempt++) {
            assertThat(
                            forgot(
                                            "unknown-" + suffix + "-" + attempt + "@example.com",
                                            "198.51.100.50")
                                    .getResponse()
                                    .getStatus())
                    .isEqualTo(202);
        }
        MvcResult ipLimited = forgot("unknown-" + suffix + "@example.com", "198.51.100.50");
        assertRateLimited(ipLimited);

        for (int attempt = 0; attempt < 5; attempt++) {
            assertThat(
                            forgot(
                                            "same-" + suffix + "@example.com",
                                            "198.51.100." + (60 + attempt))
                                    .getResponse()
                                    .getStatus())
                    .isEqualTo(202);
        }
        assertRateLimited(forgot("same-" + suffix + "@example.com", "198.51.100.70"));

        for (int attempt = 0; attempt < 10; attempt++) {
            MvcResult invalid =
                    mockMvc.perform(
                                    postJson(
                                                    "/api/v1/auth/reset-password",
                                                    resetJson(
                                                            "unknown-" + suffix,
                                                            "long enough password"))
                                            .with(remoteAddress("198.51.100.71")))
                            .andReturn();
            assertThat(invalid.getResponse().getStatus()).isEqualTo(400);
        }
        MvcResult resetLimited =
                mockMvc.perform(
                                postJson(
                                                "/api/v1/auth/reset-password",
                                                resetJson(
                                                        "unknown-" + suffix,
                                                        "long enough password"))
                                        .with(remoteAddress("198.51.100.71")))
                        .andReturn();
        assertRateLimited(resetLimited);
    }

    private void registerAndVerify(String email, String password) throws Exception {
        mockMvc.perform(
                        postJson(
                                "/api/v1/auth/register",
                                "{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}"))
                .andExpect(status().isAccepted());
        String verification = extractToken(messageFor(email));
        mockMvc.perform(
                        postJson(
                                "/api/v1/auth/verify-email",
                                "{\"token\":\"" + verification + "\"}"))
                .andExpect(status().isNoContent());
    }

    private MvcResult forgot(String email, String ip) throws Exception {
        return mockMvc.perform(
                        postJson("/api/v1/auth/forgot-password", emailJson(email))
                                .with(remoteAddress(ip)))
                .andReturn();
    }

    private JsonNode resetProblem(String token) throws Exception {
        MvcResult result =
                mockMvc.perform(
                                postJson(
                                                "/api/v1/auth/reset-password",
                                                resetJson(token, "long enough password"))
                                        .with(remoteAddress("198.51.100.30")))
                        .andExpect(status().isBadRequest())
                        .andReturn();
        return mapper.readTree(result.getResponse().getContentAsString());
    }

    private int concurrentReset(CyclicBarrier start, String token, String ip) throws Exception {
        start.await();
        return mockMvc.perform(
                        postJson(
                                        "/api/v1/auth/reset-password",
                                        resetJson(token, "Concurrent reset password"))
                                .with(remoteAddress(ip)))
                .andReturn()
                .getResponse()
                .getStatus();
    }

    private void insertUser(String email, String status) {
        Instant now = clock.instant();
        jdbc.update(
                "insert into users(id,email,password_hash,status,created_at,updated_at) values(uuidv7(),?,?,?, ?, ?)",
                email,
                "test-only-unused-hash",
                status,
                Timestamp.from(now),
                Timestamp.from(now));
    }

    private UUID userId(String email) {
        return jdbc.queryForObject("select id from users where email=?", UUID.class, email);
    }

    private boolean messageExistsFor(String email) throws Exception {
        return mailpitMessages().path("messages").toString().contains(email);
    }

    private String messageFor(String email) throws Exception {
        return messageFor(email, null);
    }

    private String messageFor(String email, String subject) throws Exception {
        for (int attempt = 0; attempt < 100; attempt++) {
            JsonNode messages = mailpitMessages().path("messages");
            for (JsonNode summary : messages) {
                if (summary.toString().contains(email)
                        && (subject == null || summary.toString().contains(subject))) {
                    String id = summary.path("ID").asText(summary.path("id").asText());
                    return mailpitGet("/api/v1/message/" + id).body();
                }
            }
            Thread.sleep(50);
        }
        throw new AssertionError("Mailpit did not receive the expected message for " + email);
    }

    private JsonNode mailpitMessages() throws Exception {
        return mapper.readTree(mailpitGet("/api/v1/messages").body());
    }

    private HttpResponse<String> mailpitGet(String path) throws Exception {
        return mailpitClient.send(
                HttpRequest.newBuilder(
                                URI.create(
                                        "http://"
                                                + MAILPIT.getHost()
                                                + ":"
                                                + MAILPIT.getMappedPort(8025)
                                                + path))
                        .GET()
                        .build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private String extractToken(String message) {
        Matcher matcher = TOKEN.matcher(message);
        assertThat(matcher.find()).isTrue();
        return matcher.group(1);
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

    private void assertRateLimited(MvcResult result) throws Exception {
        assertThat(result.getResponse().getStatus()).isEqualTo(429);
        assertThat(result.getResponse().getHeader("Retry-After")).isNotBlank();
        assertThat(result.getResponse().getContentType()).isEqualTo("application/problem+json");
        assertThat(mapper.readTree(result.getResponse().getContentAsString()).get("code").asText())
                .isEqualTo("AUTH_RATE_LIMITED");
    }

    private MockHttpServletRequestBuilder postJson(String path, String body) {
        return post(path).contentType("application/json").content(body);
    }

    private org.springframework.test.web.servlet.request.RequestPostProcessor remoteAddress(
            String ip) {
        return request -> {
            request.setRemoteAddr(ip);
            return request;
        };
    }

    private static String emailJson(String email) {
        return "{\"email\":\"" + email + "\"}";
    }

    private static String loginJson(String email, String password) {
        return "{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}";
    }

    private static String resetJson(String token, String password) {
        return "{\"token\":\"" + token + "\",\"newPassword\":\"" + password + "\"}";
    }

    private JsonNode body(MvcResult result) throws Exception {
        return mapper.readTree(result.getResponse().getContentAsString());
    }
}
