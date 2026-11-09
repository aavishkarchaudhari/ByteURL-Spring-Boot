package com.byteurl.identity.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.byteurl.identity.persistence.PasswordResetTokenEntity;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class PasswordResetServiceTests {

    private static final Instant NOW = Instant.parse("2026-11-09T12:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    @Test
    void checksTokenHashAndExpiryAtTheClockInstant() {
        String rawToken = VerificationTokenService.generate();
        var valid =
                new PasswordResetTokenEntity(
                        java.util.UUID.randomUUID(),
                        VerificationTokenService.hash(rawToken),
                        NOW.plusSeconds(1),
                        NOW.minusSeconds(60));
        var expired =
                new PasswordResetTokenEntity(
                        java.util.UUID.randomUUID(),
                        VerificationTokenService.hash(rawToken),
                        NOW,
                        NOW.minusSeconds(60));
        assertThat(PasswordResetService.isValid(valid, rawToken, CLOCK.instant())).isTrue();
        assertThat(PasswordResetService.isValid(valid, rawToken + "x", CLOCK.instant())).isFalse();
        assertThat(PasswordResetService.isValid(expired, rawToken, CLOCK.instant())).isFalse();
    }

    @Test
    void appliesTheSixtySecondCooldownFromTheDatabaseTimestamp() {
        assertThat(PasswordResetService.isInEmailCooldown(NOW.minusSeconds(59), CLOCK.instant()))
                .isTrue();
        assertThat(PasswordResetService.isInEmailCooldown(NOW.minusSeconds(60), CLOCK.instant()))
                .isFalse();
    }
}
