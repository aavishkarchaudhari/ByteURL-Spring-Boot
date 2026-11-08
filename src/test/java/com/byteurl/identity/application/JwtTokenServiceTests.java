package com.byteurl.identity.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.byteurl.identity.SecurityProperties;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.OctetSequenceKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.PlainJWT;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

class JwtTokenServiceTests {
    private static final Instant NOW = Instant.parse("2026-11-07T00:00:00Z");
    private static final String SECRET = "fixed-unit-test-secret-with-32-bytes-minimum";

    @Test
    void issuesOnlyRequiredClaimsWithKidAndConfiguredExpiry() throws Exception {
        JwtDecoder decoder =
                decoder(SECRET, "https://byteurl.test", Clock.fixed(NOW, ZoneOffset.UTC));
        AccessTokenService service =
                new AccessTokenService(
                        encoder(SECRET),
                        properties("https://byteurl.test"),
                        Clock.fixed(NOW, ZoneOffset.UTC));
        UUID userId = UUID.randomUUID();
        var issued = service.issue(userId);
        var jwt = decoder.decode(issued.token());

        assertThat(jwt.getClaims().keySet())
                .containsExactlyInAnyOrder("iss", "sub", "iat", "exp", "jti");
        assertThat(jwt.getIssuer().toString()).isEqualTo("https://byteurl.test");
        assertThat(jwt.getSubject()).isEqualTo(userId.toString());
        assertThat(jwt.getIssuedAt()).isEqualTo(NOW);
        assertThat(jwt.getExpiresAt()).isEqualTo(NOW.plus(Duration.ofMinutes(15)));
        assertThat(issued.expiresIn()).isEqualTo(900);
        assertThat(com.nimbusds.jwt.SignedJWT.parse(issued.token()).getHeader().getKeyID())
                .isEqualTo(JwtConfiguration.KEY_ID);
    }

    @Test
    void rejectsTamperedSignatureWrongIssuerExpiredAndNoneAlgorithm() throws Exception {
        JwtDecoder decoder =
                decoder(
                        SECRET,
                        "https://expected.example/issuer",
                        Clock.fixed(NOW, ZoneOffset.UTC));
        var valid =
                new AccessTokenService(
                                encoder(SECRET),
                                properties("https://expected.example/issuer"),
                                Clock.fixed(NOW, ZoneOffset.UTC))
                        .issue(UUID.randomUUID())
                        .token();
        int signatureStart = valid.lastIndexOf('.') + 1;
        String tampered =
                valid.substring(0, signatureStart)
                        + (valid.charAt(signatureStart) == 'a' ? 'b' : 'a')
                        + valid.substring(signatureStart + 1);
        assertThatThrownBy(() -> decoder.decode(tampered)).isInstanceOf(RuntimeException.class);

        String wrongIssuer =
                new AccessTokenService(
                                encoder(SECRET),
                                properties("https://other.example/issuer"),
                                Clock.fixed(NOW, ZoneOffset.UTC))
                        .issue(UUID.randomUUID())
                        .token();
        assertThatThrownBy(() -> decoder.decode(wrongIssuer)).isInstanceOf(RuntimeException.class);

        String expired =
                new AccessTokenService(
                                encoder(SECRET),
                                properties("https://expected.example/issuer"),
                                Clock.fixed(NOW.minusSeconds(3600), ZoneOffset.UTC))
                        .issue(UUID.randomUUID())
                        .token();
        assertThatThrownBy(() -> decoder.decode(expired)).isInstanceOf(RuntimeException.class);

        String none =
                new PlainJWT(
                                new JWTClaimsSet.Builder()
                                        .issuer("https://expected.example/issuer")
                                        .subject(UUID.randomUUID().toString())
                                        .expirationTime(java.util.Date.from(NOW.plusSeconds(60)))
                                        .build())
                        .serialize();
        assertThatThrownBy(() -> decoder.decode(none)).isInstanceOf(RuntimeException.class);
    }

    private static SecurityProperties properties(String issuer) {
        return new SecurityProperties(
                new SecurityProperties.Jwt(
                        SECRET, issuer, Duration.ofMinutes(15), Duration.ofDays(30)),
                new SecurityProperties.Cors(java.util.List.of("http://localhost:3000")));
    }

    private static JwtEncoder encoder(String secret) {
        SecretKey key = key(secret);
        OctetSequenceKey jwk =
                new OctetSequenceKey.Builder(key.getEncoded())
                        .keyID(JwtConfiguration.KEY_ID)
                        .algorithm(JWSAlgorithm.HS256)
                        .build();
        return new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(jwk)));
    }

    private static JwtDecoder decoder(String secret, String issuer, Clock clock) {
        JwtTimestampValidator time = new JwtTimestampValidator();
        time.setClock(clock);
        NimbusJwtDecoder decoder =
                NimbusJwtDecoder.withSecretKey(key(secret))
                        .macAlgorithm(
                                org.springframework.security.oauth2.jose.jws.MacAlgorithm.HS256)
                        .build();
        decoder.setJwtValidator(
                new DelegatingOAuth2TokenValidator<>(time, new JwtIssuerValidator(issuer)));
        return decoder;
    }

    private static SecretKey key(String secret) {
        return new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
    }
}
