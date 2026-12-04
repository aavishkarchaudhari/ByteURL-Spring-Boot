package com.byteurl.redirect;

import com.byteurl.link.LinkStatus;
import com.byteurl.link.ResolvedLink;
import java.time.Instant;
import java.util.UUID;

record CachedRedirectEntry(
        boolean found,
        UUID id,
        String code,
        String destinationUrl,
        LinkStatus status,
        Instant expiresAt,
        boolean deleted) {

    static CachedRedirectEntry notFound(String code) {
        return new CachedRedirectEntry(false, null, code, null, null, null, false);
    }

    static CachedRedirectEntry from(ResolvedLink link) {
        return new CachedRedirectEntry(
                true,
                link.id(),
                link.code(),
                link.destinationUrl(),
                link.status(),
                link.expiresAt(),
                link.deleted());
    }
}
