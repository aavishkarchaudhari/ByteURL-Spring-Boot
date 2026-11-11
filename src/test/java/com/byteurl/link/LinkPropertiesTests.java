package com.byteurl.link;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class LinkPropertiesTests {
    @Test
    void requiresAValidBase64KeyContainingAtLeastSixteenBytes() {
        assertThatThrownBy(() -> new LinkProperties("", 500))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("required");
        assertThatThrownBy(() -> new LinkProperties("not-base64!", 500))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("valid base64");
        assertThatThrownBy(
                        () ->
                                new LinkProperties(
                                        java.util.Base64.getEncoder()
                                                .encodeToString("short".getBytes()),
                                        500))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("at least 16 bytes");
    }

    @Test
    void requiresAPositivePerUserLimit() {
        assertThatThrownBy(() -> new LinkProperties(testKey(), 0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("max-per-user");
    }

    private static String testKey() {
        return java.util.Base64.getEncoder()
                .encodeToString("fixed-link-properties-test-key".getBytes());
    }
}
