package com.byteurl.identity.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;
import org.hibernate.annotations.UuidGenerator;

@Accessors(fluent = true)
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Entity
@Table(name = "password_reset_tokens")
public class PasswordResetTokenEntity {
    @Getter
    @Id
    @GeneratedValue
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    private UUID id;

    @Getter
    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "token_hash", nullable = false)
    private byte[] tokenHash;

    @Getter
    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Getter
    @Column(name = "used_at")
    private Instant usedAt;

    @Getter
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    public PasswordResetTokenEntity(
            UUID userId, byte[] tokenHash, Instant expiresAt, Instant createdAt) {
        this.userId = userId;
        this.tokenHash = tokenHash.clone();
        this.expiresAt = expiresAt;
        this.createdAt = createdAt;
    }

    public byte[] tokenHash() {
        return tokenHash.clone();
    }
}
