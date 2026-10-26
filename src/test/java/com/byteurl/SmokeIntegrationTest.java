package com.byteurl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.byteurl.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc(addFilters = false)
class SmokeIntegrationTest extends IntegrationTest {

    private final JdbcTemplate jdbcTemplate;

    private final StringRedisTemplate redisTemplate;

    private final MockMvc mockMvc;

    @Autowired
    SmokeIntegrationTest(
            JdbcTemplate jdbcTemplate, StringRedisTemplate redisTemplate, MockMvc mockMvc) {
        this.jdbcTemplate = jdbcTemplate;
        this.redisTemplate = redisTemplate;
        this.mockMvc = mockMvc;
    }

    @Test
    void startsWithMigratedPostgresAndReachableRedis() throws Exception {
        assertThat(
                        jdbcTemplate.queryForObject(
                                "select count(*) from flyway_schema_history", Integer.class))
                .isPositive();
        assertThat(
                        jdbcTemplate.queryForObject(
                                "select count(*) from information_schema.tables where table_name = 'event_publication'",
                                Integer.class))
                .isEqualTo(1);

        redisTemplate.opsForValue().set("byteurl:smoke", "ok");
        assertThat(redisTemplate.opsForValue().get("byteurl:smoke")).isEqualTo("ok");

        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(
                        result ->
                                assertThat(result.getResponse().getContentAsString())
                                        .contains("\"status\":\"UP\""));
    }
}
