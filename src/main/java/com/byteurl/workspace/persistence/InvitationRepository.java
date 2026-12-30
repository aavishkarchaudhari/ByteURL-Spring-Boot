package com.byteurl.workspace.persistence;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

public interface InvitationRepository extends JpaRepository<InvitationEntity, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<InvitationEntity> findByTokenHash(String tokenHash);
}
