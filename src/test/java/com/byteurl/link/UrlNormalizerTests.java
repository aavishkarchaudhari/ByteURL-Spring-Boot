package com.byteurl.link;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.byteurl.shared.BadRequestException;
import org.junit.jupiter.api.Test;

class UrlNormalizerTests {
    private final UrlNormalizer normalizer = new UrlNormalizer();

    @Test
    void trimsAndNormalizesSchemeHostAndDefaultPortsWhileKeepingPathQueryAndFragment() {
        assertThat(normalizer.normalize("  HTTP://EXAMPLE.COM:80/a?x=1#top  ", "https://sho.rt"))
                .isEqualTo("http://example.com/a?x=1#top");
        assertThat(normalizer.normalize("https://EXAMPLE.COM:443", "https://sho.rt"))
                .isEqualTo("https://example.com");
    }

    @Test
    void convertsInternationalDomainToPunycode() {
        assertThat(normalizer.normalize("https://bücher.example/path", "https://sho.rt"))
                .isEqualTo("https://xn--bcher-kva.example/path");
    }

    @Test
    void rejectsUnsupportedSchemesCredentialsWhitespaceControlsAndOversize() {
        for (String url :
                new String[] {
                    "javascript:alert(1)",
                    "data:text/plain,hello",
                    "file:///etc/passwd",
                    "ftp://example.com",
                    "https://user:pass@example.com",
                    "https://example.com/a b",
                    "https://example.com/\n"
                }) assertInvalid(url);
        assertInvalid("https://example.com/" + "a".repeat(2048));
    }

    @Test
    void rejectsTheShortLinkHostToPreventRedirectLoops() {
        assertInvalid("https://sho.rt/other", "https://sho.rt");
    }

    private void assertInvalid(String url) {
        assertInvalid(url, "https://sho.rt");
    }

    private void assertInvalid(String url, String base) {
        assertThatThrownBy(() -> normalizer.normalize(url, base))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("destinationUrl");
    }
}
