package com.byteurl.workspace.persistence;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MembershipRepository extends JpaRepository<MembershipEntity, MembershipId> {

    Optional<MembershipEntity> findByWorkspaceIdAndUserId(UUID workspaceId, UUID userId);

    long countByWorkspaceIdAndRole(UUID workspaceId, com.byteurl.workspace.WorkspaceRole role);

    List<MembershipEntity> findByWorkspaceId(UUID workspaceId);
}
