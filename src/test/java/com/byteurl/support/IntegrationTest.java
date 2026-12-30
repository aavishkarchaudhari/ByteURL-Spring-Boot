package com.byteurl.support;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;

public abstract class IntegrationTest {

    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:18");
    private static final GenericContainer<?> REDIS =
            new GenericContainer<>("redis:8").withExposedPorts(6379);
    protected static final GenericContainer<?> MAILPIT =
            new GenericContainer<>("axllent/mailpit:v1.32.0").withExposedPorts(1025, 8025);

    static {
        POSTGRES.start();
        REDIS.start();
        MAILPIT.start();
    }

    @DynamicPropertySource
    static void registerContainerProperties(DynamicPropertyRegistry registry) {
        registry.add(
                "byteurl.security.jwt.secret",
                () -> "test-only-byteurl-jwt-secret-32-bytes-minimum");
        registry.add(
                "byteurl.link.code-key",
                () -> "Ynl0ZXVybC1maXhlZC10ZXN0LWtleS0wMDAwMDAwMDAwMDAwMDA=");
        registry.add("byteurl.security.jwt.issuer", () -> "https://byteurl.test");
        registry.add("byteurl.workspace.frontend-base-url", () -> "http://localhost:3000");
        registry.add("byteurl.notification.from-address", () -> "test@byteurl.local");
        registry.add("byteurl.notification.from-name", () -> "ByteURL Test");
        registry.add("byteurl.notification.frontend-base-url", () -> "http://localhost:3000");
        registry.add("spring.mail.username", () -> "");
        registry.add("spring.mail.password", () -> "");
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", REDIS::getFirstMappedPort);
        registry.add("spring.mail.host", MAILPIT::getHost);
        registry.add("spring.mail.port", MAILPIT::getFirstMappedPort);
    }

    protected static void clearUserTables(JdbcTemplate jdbc) {
        jdbc.update("delete from click_events");
        jdbc.update("delete from links");
        jdbc.update("delete from password_reset_tokens");
        jdbc.update("delete from refresh_tokens");
        jdbc.update("delete from email_verifications");
        jdbc.update("delete from users");
    }
}
