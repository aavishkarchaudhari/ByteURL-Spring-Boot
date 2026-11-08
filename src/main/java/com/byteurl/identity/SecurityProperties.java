package com.byteurl.identity;

import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("byteurl.security")
public record SecurityProperties(Jwt jwt, Cors cors) {
    public SecurityProperties {
        jwt =
                jwt == null
                        ? new Jwt(
                                "",
                                "https://byteurl.local",
                                Duration.ofMinutes(15),
                                Duration.ofDays(30))
                        : jwt;
        cors = cors == null ? new Cors(List.of("http://localhost:3000")) : cors;
    }

    public record Jwt(
            String secret, String issuer, Duration accessTokenTtl, Duration refreshTokenTtl) {
        public Jwt {
            secret = secret == null ? "" : secret;
            issuer = issuer == null || issuer.isBlank() ? "https://byteurl.local" : issuer;
            accessTokenTtl = accessTokenTtl == null ? Duration.ofMinutes(15) : accessTokenTtl;
            refreshTokenTtl = refreshTokenTtl == null ? Duration.ofDays(30) : refreshTokenTtl;
        }
    }

    public record Cors(List<String> allowedOrigins) {
        public Cors {
            allowedOrigins =
                    allowedOrigins == null
                            ? List.of("http://localhost:3000")
                            : List.copyOf(allowedOrigins);
            if (allowedOrigins.isEmpty()
                    || allowedOrigins.stream().anyMatch(origin -> origin.contains("*"))) {
                throw new IllegalArgumentException(
                        "CORS origins must be explicit and cannot include a wildcard");
            }
        }
    }
}
