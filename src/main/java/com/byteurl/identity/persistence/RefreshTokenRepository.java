package com.byteurl.identity.persistence;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface RefreshTokenRepository extends JpaRepository<RefreshTokenEntity, UUID> {
    Optional<RefreshTokenEntity> findByTokenHash(String tokenHash);

    @Modifying
    @Query(
            value =
                    "UPDATE refresh_tokens SET rotated_at=:now, replaced_by_id=:replacedBy WHERE token_hash=:hash AND rotated_at IS NULL AND revoked_at IS NULL AND expires_at > :now",
            nativeQuery = true)
    int consume(
            @Param("hash") String hash,
            @Param("replacedBy") UUID replacedBy,
            @Param("now") Instant now);

    @Modifying
    @Query(
            value =
                    "UPDATE refresh_tokens SET revoked_at=:now WHERE family_id=:family AND revoked_at IS NULL",
            nativeQuery = true)
    int revokeFamily(@Param("family") UUID family, @Param("now") Instant now);

    @Modifying
    @Query(
            value =
                    "UPDATE refresh_tokens SET revoked_at=:now WHERE user_id=:user AND revoked_at IS NULL",
            nativeQuery = true)
    int revokeAllForUser(@Param("user") UUID user, @Param("now") Instant now);

    List<RefreshTokenEntity> findAllByFamilyId(UUID familyId);
}
