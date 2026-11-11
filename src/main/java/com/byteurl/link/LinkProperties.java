package com.byteurl.link;

import java.util.Base64;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("byteurl.link")
public record LinkProperties(String codeKey, int maxPerUser) {
    private static final int MIN_KEY_BYTES = 16;

    public LinkProperties {
        if (maxPerUser < 1) throw new IllegalArgumentException("max-per-user must be positive");
        if (codeKey == null || codeKey.isBlank()) {
            throw new IllegalArgumentException("byteurl.link.code-key is required");
        }
        try {
            if (Base64.getDecoder().decode(codeKey).length < MIN_KEY_BYTES) {
                throw new IllegalArgumentException(
                        "byteurl.link.code-key must decode to at least 16 bytes");
            }
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException(
                    "byteurl.link.code-key must be valid base64 containing at least 16 bytes",
                    exception);
        }
    }

    public byte[] decodedCodeKey() {
        return Base64.getDecoder().decode(codeKey);
    }
}
