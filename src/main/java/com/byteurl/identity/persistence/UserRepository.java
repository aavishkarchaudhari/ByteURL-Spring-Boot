package com.byteurl.identity.persistence;

import com.byteurl.identity.IdentityUserLookup;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface UserRepository extends JpaRepository<UserEntity, UUID>, IdentityUserLookup {

    @Override
    @Query("select u.email from UserEntity u where u.id = :userId")
    Optional<String> findEmailByUserId(@Param("userId") UUID userId);

    Optional<UserEntity> findByEmail(String email);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query(
            "select u from UserEntity u where u.email = :email and u.status = com.byteurl.identity.UserStatus.ACTIVE")
    Optional<UserEntity> findActiveByEmailForUpdate(@Param("email") String email);

    @Modifying
    @Query(
            "update UserEntity u set u.passwordHash = :passwordHash, u.updatedAt = :updatedAt where u.id = :id")
    int updatePasswordHash(
            @Param("id") UUID id,
            @Param("passwordHash") String passwordHash,
            @Param("updatedAt") java.time.Instant updatedAt);

    @Modifying
    @Transactional
    @Query(
            value =
                    """
            INSERT INTO users (id, email, password_hash, status, email_verified_at, created_at, updated_at)
            VALUES (uuidv7(), :email, :passwordHash, 'ACTIVE', :createdAt, :createdAt, :createdAt)
            ON CONFLICT (email) DO NOTHING
            """,
            nativeQuery = true)
    int insertIfEmailAbsent(
            @Param("email") String email,
            @Param("passwordHash") String passwordHash,
            @Param("createdAt") java.time.Instant createdAt);
}
