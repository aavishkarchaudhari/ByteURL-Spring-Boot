package com.byteurl.identity.application;

import com.byteurl.identity.SecurityProperties;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.OctetSequenceKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.nimbusds.jose.proc.SecurityContext;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

@Configuration(proxyBeanMethods = false)
public class JwtConfiguration {
    static final String KEY_ID = "byteurl-hs256-v1";
    static final String TEST_SECRET = "test-only-byteurl-jwt-secret-32-bytes-minimum";
    static final String LOCAL_SECRET = "local-only-byteurl-jwt-secret-32-bytes-minimum";

    @Bean
    SecretKey jwtSecretKey(SecurityProperties properties, Environment environment) {
        String secret = properties.jwt().secret();
        boolean test =
                environment.acceptsProfiles(org.springframework.core.env.Profiles.of("test"));
        boolean local =
                environment.acceptsProfiles(org.springframework.core.env.Profiles.of("local"));
        if (secret == null || secret.isBlank()) {
            if (test) secret = TEST_SECRET;
            else if (local) secret = LOCAL_SECRET;
            else throw new IllegalStateException("byteurl.security.jwt.secret must be configured");
        }
        byte[] key = secret.getBytes(StandardCharsets.UTF_8);
        if (key.length < 32) {
            if (!test && !local)
                throw new IllegalStateException("JWT secret must contain at least 32 bytes");
            throw new IllegalStateException("Configured JWT secret must contain at least 32 bytes");
        }
        return new SecretKeySpec(key, "HmacSHA256");
    }

    @Bean
    JwtEncoder jwtEncoder(SecretKey jwtSecretKey) {
        OctetSequenceKey key =
                new OctetSequenceKey.Builder(jwtSecretKey.getEncoded())
                        .keyID(KEY_ID)
                        .algorithm(JWSAlgorithm.HS256)
                        .build();
        return new NimbusJwtEncoder(new ImmutableJWKSet<SecurityContext>(new JWKSet(key)));
    }

    @Bean
    JwtDecoder jwtDecoder(SecretKey jwtSecretKey, SecurityProperties properties, Clock clock) {
        NimbusJwtDecoder decoder =
                NimbusJwtDecoder.withSecretKey(jwtSecretKey)
                        .macAlgorithm(MacAlgorithm.HS256)
                        .build();
        JwtTimestampValidator timestamps = new JwtTimestampValidator();
        timestamps.setClock(clock);
        decoder.setJwtValidator(
                new DelegatingOAuth2TokenValidator<>(
                        timestamps, new JwtIssuerValidator(properties.jwt().issuer())));
        return decoder;
    }
}
