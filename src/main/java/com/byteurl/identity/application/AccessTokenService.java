package com.byteurl.identity.application;

import com.byteurl.identity.SecurityProperties;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;

@Service
public class AccessTokenService {
    private final JwtEncoder encoder;
    private final SecurityProperties properties;
    private final Clock clock;

    public AccessTokenService(JwtEncoder encoder, SecurityProperties properties, Clock clock) {
        this.encoder = encoder;
        this.properties = properties;
        this.clock = clock;
    }

    public IssuedAccessToken issue(UUID userId) {
        Instant now = clock.instant();
        Instant expiresAt = now.plus(properties.jwt().accessTokenTtl());
        JwtClaimsSet claims =
                JwtClaimsSet.builder()
                        .issuer(properties.jwt().issuer())
                        .subject(userId.toString())
                        .issuedAt(now)
                        .expiresAt(expiresAt)
                        .id(UUID.randomUUID().toString())
                        .build();
        JwsHeader header =
                JwsHeader.with(MacAlgorithm.HS256).keyId(JwtConfiguration.KEY_ID).build();
        return new IssuedAccessToken(
                encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue(),
                properties.jwt().accessTokenTtl().toSeconds());
    }

    public record IssuedAccessToken(String token, long expiresIn) {}
}
