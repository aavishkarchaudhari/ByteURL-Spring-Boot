package com.byteurl.link;

import java.util.Optional;

public interface LinkLookup {
    Optional<ResolvedLink> findByCode(String code);
}
