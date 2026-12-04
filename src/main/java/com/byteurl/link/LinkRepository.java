package com.byteurl.link;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface LinkRepository extends JpaRepository<Link, UUID> {
    Optional<Link> findByCode(String code);

    Optional<Link> findByIdAndUserIdAndDeletedAtIsNull(UUID id, UUID userId);

    Optional<Link> findByIdAndUserId(UUID id, UUID userId);

    long countByUserIdAndDeletedAtIsNull(UUID userId);

    @Query(
            """
            select l from Link l where l.userId = :userId and l.deletedAt is null
              and (:status is null or l.status = :status)
            """)
    Page<Link> findOwned(
            @Param("userId") UUID userId, @Param("status") LinkStatus status, Pageable pageable);

    @Query(
            """
            select l from Link l where l.userId = :userId and l.deletedAt is null
              and (:status is null or l.status = :status)
              and (lower(l.title) like :query escape '\\'
                   or lower(l.destinationUrl) like :query escape '\\'
                   or lower(l.code) like :query escape '\\')
            """)
    Page<Link> search(
            @Param("userId") UUID userId,
            @Param("status") LinkStatus status,
            @Param("query") String query,
            Pageable pageable);
}
