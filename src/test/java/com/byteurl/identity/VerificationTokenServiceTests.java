package com.byteurl.identity;

import static org.assertj.core.api.Assertions.assertThat;

import com.byteurl.identity.application.VerificationTokenService;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import org.junit.jupiter.api.Test;

class VerificationTokenServiceTests {

    @Test
    void generatesThirtyTwoRandomBytesAsUrlSafeToken() {
        String token = VerificationTokenService.generate();

        assertThat(Base64.getUrlDecoder().decode(token)).hasSize(32);
        assertThat(token).doesNotContain("+", "/", "=");
    }

    @Test
    void hashesWithoutRetainingOrMatchingTheRawToken() {
        String token = VerificationTokenService.generate();
        byte[] hash = VerificationTokenService.hash(token);

        assertThat(hash).hasSize(32);
        assertThat(new String(hash, StandardCharsets.ISO_8859_1)).doesNotContain(token);
        assertThat(VerificationTokenService.matches(token, hash)).isTrue();
        assertThat(VerificationTokenService.matches(token + "x", hash)).isFalse();
    }
}
