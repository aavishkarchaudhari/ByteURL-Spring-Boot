package com.byteurl.link;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ShortCodeGeneratorTests {
    private static final byte[] KEY = "fixed-unit-test-key-with-at-least-16".getBytes();

    @Test
    void feistelPermutationCanBeReversedAndDoesNotProduceSequentialCodes() {
        ShortCodeGenerator generator =
                new ShortCodeGenerator(
                        null,
                        new LinkProperties(java.util.Base64.getEncoder().encodeToString(KEY), 500));
        for (long value = 0; value < 10_000; value++) {
            assertThat(generator.unscramble(generator.scramble(value))).isEqualTo(value);
        }
        assertThat(generator.scramble(1)).isNotEqualTo(generator.scramble(2) - 1);
    }

    @Test
    void base62CodesAreUniqueInLargeRangeAndAtLeastSevenCharacters() {
        Set<String> codes = new HashSet<>();
        for (long value = 0; value < 100_000; value++) {
            String code = ShortCodeGenerator.encode(value);
            assertThat(code).matches("[0-9A-Za-z]+").hasSizeGreaterThanOrEqualTo(7);
            codes.add(code);
        }
        assertThat(codes).hasSize(100_000);
    }
}
