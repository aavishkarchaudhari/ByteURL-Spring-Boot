package com.byteurl.link;

import java.time.Instant;
import java.util.UUID;

public record ResolvedLink(
        UUID id,
        String code,
        String destinationUrl,
        LinkStatus status,
        Instant expiresAt,
        boolean deleted) {}
