package com.byteurl.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.byteurl.support.IntegrationTest;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class IdentityApiIntegrationTest extends IntegrationTest {

    private static final Pattern TOKEN = Pattern.compile("token=([A-Za-z0-9_-]+)");

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbcTemplate;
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
    void registersEmailsAndActivatesUserThroughMailpitVerification() throws Exception {
        register("verify@example.com");
        String message = latestMail();
        String token = extractToken(message);

        mockMvc.perform(jsonPost("/api/v1/auth/verify-email", "{\"token\":\"" + token + "\"}"))
                .andExpect(status().isNoContent());

        assertThat(jdbcTemplate.queryForObject("select status from users", String.class))
                .isEqualTo("ACTIVE");
        assertThat(jdbcTemplate.queryForObject("select password_hash from users", String.class))
                .startsWith("$argon2id$");

        mockMvc.perform(jsonPost("/api/v1/auth/verify-email", "{\"token\":\"" + token + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(
                        result ->
                                assertThat(result.getResponse().getContentAsString())
                                        .contains("AUTH_VERIFICATION_TOKEN_INVALID"));
    }

    @Test
    void resendReturnsAcceptedAndHonorsDatabaseCooldown() throws Exception {
        register("resend@example.com");
        int initialCount = countVerifications();

        mockMvc.perform(
                        jsonPost(
                                "/api/v1/auth/resend-verification",
                                "{\"email\":\"resend@example.com\"}"))
                .andExpect(status().isAccepted());

        assertThat(countVerifications()).isEqualTo(initialCount);
    }

    private void register(String email) throws Exception {
        mockMvc.perform(
                        jsonPost(
                                "/api/v1/auth/register",
                                "{\"email\":\""
                                        + email
                                        + "\",\"password\":\"correct horse battery\"}"))
                .andExpect(status().isAccepted());
    }

    private MockHttpServletRequestBuilder jsonPost(String path, String body) {
        return post(path).contentType("application/json").content(body);
    }

    private int countVerifications() {
        return jdbcTemplate.queryForObject(
                "select count(*) from email_verifications", Integer.class);
    }

    private String latestMail() throws Exception {
        HttpClient client = HttpClient.newHttpClient();
        for (int attempt = 0; attempt < 30; attempt++) {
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
            if (response.statusCode() == 200) {
                JsonNode messages = objectMapper.readTree(response.body()).path("messages");
                for (JsonNode summary : messages) {
                    if (summary.toString().contains("verify@example.com")) {
                        String id = summary.path("ID").asText(summary.path("id").asText());
                        HttpResponse<String> detail =
                                client.send(
                                        HttpRequest.newBuilder(
                                                        URI.create(
                                                                "http://"
                                                                        + MAILPIT.getHost()
                                                                        + ":"
                                                                        + MAILPIT.getMappedPort(
                                                                                8025)
                                                                        + "/api/v1/message/"
                                                                        + id))
                                                .GET()
                                                .build(),
                                        HttpResponse.BodyHandlers.ofString());
                        return detail.body();
                    }
                }
            }
            Thread.sleep(100);
        }
        throw new AssertionError("Mailpit did not receive the verification email");
    }

    private String extractToken(String message) {
        Matcher matcher = TOKEN.matcher(message);
        assertThat(matcher.find()).isTrue();
        return matcher.group(1);
    }
}
