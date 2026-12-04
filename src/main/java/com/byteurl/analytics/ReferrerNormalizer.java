package com.byteurl.analytics;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;

final class ReferrerNormalizer {

    static final int MAX_LENGTH = 200;

    private ReferrerNormalizer() {}

    static String normalize(String rawReferrer) {
        if (rawReferrer == null || rawReferrer.isBlank()) return null;
        String trimmed = rawReferrer.trim();
        try {
            URI uri = new URI(trimmed);
            String scheme = uri.getScheme();
            String host = uri.getHost();
            if (scheme == null || host == null || host.isBlank()) return null;
            String lowerScheme = scheme.toLowerCase(Locale.ROOT);
            if (!lowerScheme.equals("http") && !lowerScheme.equals("https")) return null;
            String normalized = lowerScheme + "://" + host.toLowerCase(Locale.ROOT);
            return truncate(normalized);
        } catch (URISyntaxException exception) {
            return null;
        }
    }

    static String truncate(String value) {
        if (value == null || value.isBlank()) return null;
        return value.length() <= MAX_LENGTH ? value : value.substring(0, MAX_LENGTH);
    }
}
