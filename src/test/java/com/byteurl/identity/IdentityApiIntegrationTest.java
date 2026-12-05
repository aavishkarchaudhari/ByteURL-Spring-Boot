package com.byteurl.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.byteurl.support.IntegrationTest;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.Timestamp;
import java.util.UUID;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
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
class IdentityApiIntegrationTest extends IntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private DataSource dataSource;
    @Autowired private ObjectMapper objectMapper;

    @BeforeEach
    void clearUsers() {
        jdbcTemplate.execute("delete from links");
        jdbcTemplate.execute("delete from password_reset_tokens");
        jdbcTemplate.execute("delete from refresh_tokens");
        jdbcTemplate.execute("delete from email_verifications");
        jdbcTemplate.execute("delete from users");
    }

    @Test
    void registerCreatesActiveUserWithoutVerificationEmailAndAllowsImmediateLogin()
            throws Exception {
        String email = "instant-" + UUID.randomUUID() + "@example.com";
        register(email, "correct horse battery");

        assertThat(
                        jdbcTemplate.queryForObject(
                                "select status from users where email=?", String.class, email))
                .isEqualTo("ACTIVE");
        assertThat(
                        jdbcTemplate.queryForObject(
                                "select email_verified_at is not null from users where email=?",
                                Boolean.class,
                                email))
                .isTrue();
        assertThat(
                        jdbcTemplate.queryForObject(
                                "select password_hash from users where email=?",
                                String.class,
                                email))
                .startsWith("$argon2id$");
        assertThat(
                        jdbcTemplate.queryForObject(
                                "select count(*) from email_verifications", Integer.class))
                .isZero();
        assertThat(mailpitMessages()).doesNotContain(email);

        MvcResult loginResult =
                mockMvc.perform(
                                jsonPost(
                                        "/api/v1/auth/login",
                                        "{\"email\":\""
                                                + email
                                                + "\",\"password\":\"correct horse battery\"}"))
                        .andExpect(status().isOk())
                        .andReturn();
        JsonNode loginBody = objectMapper.readTree(loginResult.getResponse().getContentAsString());
        String accessToken = loginBody.get("accessToken").asText();
        assertThat(accessToken).isNotBlank();
        assertThat(loginBody.get("refreshToken").asText()).isNotBlank();

        // Duplicate registration returns the same generic 202 without modifying the existing user.
        register(email, "different horse battery");
        assertThat(jdbcTemplate.queryForObject("select count(*) from users", Integer.class))
                .isEqualTo(1);

        // Deleted verification endpoints are denied when unauthenticated and 404 when
        // authenticated.
        mockMvc.perform(jsonPost("/api/v1/auth/verify-email", "{\"token\":\"abc\"}"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(
                        jsonPost(
                                "/api/v1/auth/resend-verification",
                                "{\"email\":\"" + email + "\"}"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(
                        jsonPost("/api/v1/auth/verify-email", "{\"token\":\"abc\"}")
                                .header("Authorization", "Bearer " + accessToken))
                .andExpect(status().isNotFound());
        mockMvc.perform(
                        jsonPost(
                                        "/api/v1/auth/resend-verification",
                                        "{\"email\":\"" + email + "\"}")
                                .header("Authorization", "Bearer " + accessToken))
                .andExpect(status().isNotFound());
    }

    @Test
    void migrationV12ActivatesExistingPendingVerificationUsersOnPostgreSql() {
        String schema = "v12_migration_test_" + UUID.randomUUID().toString().replace("-", "");
        jdbcTemplate.execute("CREATE SCHEMA " + schema);
        try {
            Flyway.configure()
                    .dataSource(dataSource)
                    .schemas(schema)
                    .locations("classpath:db/migration")
                    .target("11")
                    .load()
                    .migrate();

            jdbcTemplate.update(
                    "INSERT INTO "
                            + schema
                            + ".users (id, email, password_hash, status, email_verified_at, created_at, updated_at) "
                            + "VALUES (uuidv7(), ?, 'hash', 'PENDING_VERIFICATION', NULL, now(), now())",
                    "legacy-pending@example.com");

            Flyway.configure()
                    .dataSource(dataSource)
                    .schemas(schema)
                    .locations("classpath:db/migration")
                    .load()
                    .migrate();

            String status =
                    jdbcTemplate.queryForObject(
                            "SELECT status FROM " + schema + ".users WHERE email=?",
                            String.class,
                            "legacy-pending@example.com");
            Timestamp verifiedAt =
                    jdbcTemplate.queryForObject(
                            "SELECT email_verified_at FROM " + schema + ".users WHERE email=?",
                            Timestamp.class,
                            "legacy-pending@example.com");
            assertThat(status).isEqualTo("ACTIVE");
            assertThat(verifiedAt).isNotNull();
        } finally {
            jdbcTemplate.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE");
        }
    }

    private void register(String email, String password) throws Exception {
        MvcResult result =
                mockMvc.perform(
                                jsonPost(
                                        "/api/v1/auth/register",
                                        "{\"email\":\""
                                                + email
                                                + "\",\"password\":\""
                                                + password
                                                + "\"}"))
                        .andExpect(status().isAccepted())
                        .andReturn();
        assertThat(result.getResponse().getContentAsString()).isEmpty();
    }

    private MockHttpServletRequestBuilder jsonPost(String path, String body) {
        return post(path).contentType("application/json").content(body);
    }

    private String mailpitMessages() throws Exception {
        HttpClient client = HttpClient.newHttpClient();
        HttpResponse<String> response =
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
        assertThat(response.statusCode()).isEqualTo(200);
        return response.body();
    }
}
