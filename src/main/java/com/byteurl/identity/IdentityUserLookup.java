package com.byteurl.identity;

import java.util.Optional;
import java.util.UUID;

/** Exposes the minimum account data other modules need without exposing identity persistence. */
public interface IdentityUserLookup {

    Optional<String> findEmailByUserId(UUID userId);
}
