package com.byteurl.identity.persistence;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PasswordResetTokenRepository
        extends JpaRepository<PasswordResetTokenEntity, UUID> {

    Optional<PasswordResetTokenEntity> findByTokenHash(byte[] tokenHash);

    Optional<PasswordResetTokenEntity> findTopByUserIdOrderByCreatedAtDesc(UUID userId);

    @Modifying
    @Query(
            "update PasswordResetTokenEntity t set t.usedAt = :now where t.userId = :userId and t.usedAt is null")
    int invalidateUnusedForUser(@Param("userId") UUID userId, @Param("now") Instant now);

    @Modifying
    @Query(
            value =
                    "UPDATE password_reset_tokens SET used_at=:now WHERE id=:id AND used_at IS NULL AND expires_at > :now",
            nativeQuery = true)
    int consume(@Param("id") UUID id, @Param("now") Instant now);

    @Modifying
    @Query(
            "update PasswordResetTokenEntity t set t.usedAt = :now where t.userId = :userId and t.id <> :tokenId and t.usedAt is null")
    int invalidateOtherUnusedForUser(
            @Param("userId") UUID userId,
            @Param("tokenId") UUID tokenId,
            @Param("now") Instant now);
}
