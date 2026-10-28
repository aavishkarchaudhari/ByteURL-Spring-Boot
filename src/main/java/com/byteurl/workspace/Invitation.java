package com.byteurl.workspace;

import java.time.Instant;
import java.util.UUID;

public record Invitation(
        UUID id,
        UUID workspaceId,
        String email,
        WorkspaceRole role,
        Instant expiresAt,
        boolean revoked,
        boolean accepted) {}
