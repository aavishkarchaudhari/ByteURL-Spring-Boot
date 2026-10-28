package com.byteurl.workspace;

import java.time.Instant;
import java.util.UUID;

public record Membership(UUID workspaceId, UUID userId, WorkspaceRole role, Instant createdAt) {}
