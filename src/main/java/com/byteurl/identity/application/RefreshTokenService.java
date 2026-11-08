package com.byteurl.identity.application;

import com.byteurl.identity.SecurityProperties;
import com.byteurl.identity.persistence.RefreshTokenEntity;
import com.byteurl.identity.persistence.RefreshTokenRepository;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RefreshTokenService {
    private final RefreshTokenRepository repository;
    private final SecurityProperties properties;
    private final Clock clock;

    public RefreshTokenService(
            RefreshTokenRepository repository, SecurityProperties properties, Clock clock) {
        this.repository = repository;
        this.properties = properties;
        this.clock = clock;
    }

    @Transactional
    public String issue(UUID userId, String userAgent) {
        String raw = generate();
        Instant now = clock.instant();
        repository.saveAndFlush(
                new RefreshTokenEntity(
                        userId,
                        UUID.randomUUID(),
                        hash(raw),
                        now,
                        now.plus(properties.jwt().refreshTokenTtl()),
                        truncate(userAgent)));
        return raw;
    }

    @Transactional
    public Optional<Rotation> rotate(String raw, String userAgent) {
        if (raw == null || raw.isBlank()) return Optional.empty();
        Instant now = clock.instant();
        String oldHash = hash(raw);
        RefreshTokenEntity old = repository.findByTokenHash(oldHash).orElse(null);
        if (old == null) return Optional.empty();
        if (old.rotatedAt() != null) {
            repository.revokeFamily(old.familyId(), now);
            return Optional.empty();
        }
        if (old.revokedAt() != null || !old.expiresAt().isAfter(now)) return Optional.empty();
        String replacement = generate();
        RefreshTokenEntity next =
                repository.saveAndFlush(
                        new RefreshTokenEntity(
                                old.userId(),
                                old.familyId(),
                                hash(replacement),
                                now,
                                now.plus(properties.jwt().refreshTokenTtl()),
                                truncate(userAgent)));
        int consumed = repository.consume(oldHash, next.id(), now);
        if (consumed != 1) {
            repository.revokeFamily(old.familyId(), now);
            return Optional.empty();
        }
        return Optional.of(new Rotation(old.userId(), replacement));
    }

    @Transactional
    public void logout(String raw) {
        if (raw == null || raw.isBlank()) return;
        repository
                .findByTokenHash(hash(raw))
                .ifPresent(token -> repository.revokeFamily(token.familyId(), clock.instant()));
    }

    @Transactional
    public void logoutAll(UUID userId) {
        repository.revokeAllForUser(userId, clock.instant());
    }

    static String generate() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static final SecureRandom RANDOM = new SecureRandom();

    static String hash(String raw) {
        try {
            return java.util.HexFormat.of()
                    .formatHex(
                            MessageDigest.getInstance("SHA-256")
                                    .digest(raw.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private static String truncate(String value) {
        return value == null ? null : value.substring(0, Math.min(value.length(), 200));
    }

    public record Rotation(UUID userId, String refreshToken) {}
}
