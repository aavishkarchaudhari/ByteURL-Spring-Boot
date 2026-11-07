package com.byteurl.identity.persistence;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface UserRepository extends JpaRepository<UserEntity, UUID> {

    Optional<UserEntity> findByEmail(String email);

    @Modifying
    @Transactional
    @Query(
            value =
                    """
            INSERT INTO users (id, email, password_hash, status, created_at, updated_at)
            VALUES (uuidv7(), :email, :passwordHash, 'PENDING_VERIFICATION', :createdAt, :createdAt)
            ON CONFLICT (email) DO NOTHING
            """,
            nativeQuery = true)
    int insertIfEmailAbsent(
            @Param("email") String email,
            @Param("passwordHash") String passwordHash,
            @Param("createdAt") java.time.Instant createdAt);

    @Modifying
    @Query(
            "update UserEntity u set u.status = com.byteurl.identity.UserStatus.ACTIVE, u.emailVerifiedAt = :verifiedAt, u.updatedAt = :verifiedAt where u.id = :id and u.status = com.byteurl.identity.UserStatus.PENDING_VERIFICATION")
    int activatePendingUser(
            @Param("id") UUID id, @Param("verifiedAt") java.time.Instant verifiedAt);
}
