package com.byteurl.workspace.persistence;

import java.io.Serializable;
import java.util.UUID;

public record MembershipId(UUID workspaceId, UUID userId) implements Serializable {}
