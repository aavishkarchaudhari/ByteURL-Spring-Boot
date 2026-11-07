package com.byteurl.identity.persistence;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface EmailVerificationRepository extends JpaRepository<EmailVerificationEntity, UUID> {

    @Modifying
    @Query("delete from EmailVerificationEntity v where v.userId = :userId and v.usedAt is null")
    int deleteUnusedByUserId(@Param("userId") UUID userId);

    @Query("select v from EmailVerificationEntity v where v.tokenHash = :tokenHash")
    Optional<EmailVerificationEntity> findByTokenHash(@Param("tokenHash") byte[] tokenHash);

    Optional<EmailVerificationEntity> findTopByUserIdOrderByCreatedAtDesc(UUID userId);

    @Modifying
    @Query(
            "update EmailVerificationEntity v set v.usedAt = :usedAt where v.id = :id and v.usedAt is null")
    int markUsed(@Param("id") UUID id, @Param("usedAt") Instant usedAt);
}
