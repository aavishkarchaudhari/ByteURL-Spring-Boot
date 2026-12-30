package com.byteurl.link;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ShortCodeGeneratorTests {
    private static final byte[] KEY = "fixed-unit-test-key-with-at-least-16".getBytes();

    @Test
    void feistelPermutationCanBeReversedAndProducesSixCharCodes() {
        ShortCodeGenerator generator =
                new ShortCodeGenerator(
                        null,
                        new LinkProperties(java.util.Base64.getEncoder().encodeToString(KEY), 100));
        Set<String> codes = new HashSet<>();
        for (long value = 0; value < 10_000; value++) {
            long scrambled = generator.scramble(value);
            assertThat(generator.unscramble(scrambled)).isEqualTo(value);
            String code = ShortCodeGenerator.encode(scrambled);
            assertThat(code).matches("[0-9A-Za-z]{6}");
            codes.add(code);
        }
        assertThat(codes).hasSize(10_000);
        assertThat(generator.scramble(1)).isNotEqualTo(generator.scramble(2) - 1);

        long overflowValue = ShortCodeGenerator.SIX_CHAR_SPACE + 42L;
        long overflowScrambled = generator.scramble(overflowValue);
        assertThat(generator.unscramble(overflowScrambled)).isEqualTo(overflowValue);
        assertThat(ShortCodeGenerator.encode(overflowScrambled)).hasSizeGreaterThanOrEqualTo(7);
    }

    @Test
    void base62CodesAreUniqueInLargeRangeAndAtLeastSixCharacters() {
        Set<String> codes = new HashSet<>();
        for (long value = 0; value < 100_000; value++) {
            String code = ShortCodeGenerator.encode(value);
            assertThat(code).matches("[0-9A-Za-z]+").hasSizeGreaterThanOrEqualTo(6);
            codes.add(code);
        }
        assertThat(codes).hasSize(100_000);
    }
}
