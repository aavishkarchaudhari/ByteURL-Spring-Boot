package com.byteurl.workspace;

import java.util.UUID;

public interface WorkspaceService {

    Workspace createPersonalWorkspace(UUID userId, String displayName);

    Membership changeRole(UUID workspaceId, UUID actorId, UUID memberId, WorkspaceRole role);

    void removeMember(UUID workspaceId, UUID actorId, UUID memberId);

    void leave(UUID workspaceId, UUID userId);
}
