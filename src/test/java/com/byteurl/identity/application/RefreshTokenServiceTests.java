package com.byteurl.identity.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Base64;
import org.junit.jupiter.api.Test;

class RefreshTokenServiceTests {
    @Test
    void generatesThirtyTwoRandomBytesAndStoresOnlySha256HexHash() {
        String raw = RefreshTokenService.generate();
        assertThat(Base64.getUrlDecoder().decode(raw)).hasSize(32);
        assertThat(RefreshTokenService.hash(raw))
                .hasSize(64)
                .matches("[0-9a-f]{64}")
                .isNotEqualTo(raw);
        assertThat(RefreshTokenService.hash("abc"))
                .isEqualTo("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
    }
}
