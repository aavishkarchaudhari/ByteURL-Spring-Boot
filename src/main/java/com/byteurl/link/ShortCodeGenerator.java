package com.byteurl.link;

import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.stereotype.Component;

@Component
public class ShortCodeGenerator {
    static final long SIX_CHAR_SPACE = 56_800_235_584L; // 62^6
    private static final String BASE62 =
            "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz";
    private static final int COMPACT_HALF_BITS = 18;
    private static final long COMPACT_HALF_MASK = (1L << COMPACT_HALF_BITS) - 1;
    private static final int FULL_HALF_BITS = 32;
    private static final long FULL_HALF_MASK = 0xffff_ffffL;
    private final JdbcOperations jdbc;
    private final byte[] key;

    public ShortCodeGenerator(JdbcOperations jdbc, LinkProperties properties) {
        this.jdbc = jdbc;
        this.key = properties.decodedCodeKey();
    }

    public String nextCode() {
        Long value = jdbc.queryForObject("select nextval('link_code_seq')", Long.class);
        return encode(
                scramble(java.util.Objects.requireNonNull(value, "Sequence returned no value")));
    }

    /**
     * Scrambles sequence values bijectively into 6-character Base62 space [0, 62^6) via
     * cycle-walking 36-bit Feistel, falling back to full 64-bit Feistel outside that range.
     */
    public long scramble(long value) {
        if (value >= 0 && value < SIX_CHAR_SPACE) {
            long current = value;
            do {
                current = feistelPermute(current, COMPACT_HALF_BITS, COMPACT_HALF_MASK);
            } while (current >= SIX_CHAR_SPACE);
            return current;
        }
        long current = value;
        do {
            current = feistelPermute(current, FULL_HALF_BITS, FULL_HALF_MASK);
        } while (Long.compareUnsigned(current, SIX_CHAR_SPACE) < 0);
        return current;
    }

    public long unscramble(long value) {
        if (value >= 0 && value < SIX_CHAR_SPACE) {
            long current = value;
            do {
                current = feistelUnpermute(current, COMPACT_HALF_BITS, COMPACT_HALF_MASK);
            } while (current >= SIX_CHAR_SPACE);
            return current;
        }
        long current = value;
        do {
            current = feistelUnpermute(current, FULL_HALF_BITS, FULL_HALF_MASK);
        } while (Long.compareUnsigned(current, SIX_CHAR_SPACE) < 0);
        return current;
    }

    private long feistelPermute(long value, int halfBits, long halfMask) {
        int left = (int) ((value >>> halfBits) & halfMask);
        int right = (int) (value & halfMask);
        for (int round = 0; round < 6; round++) {
            int nextLeft = right;
            int nextRight = (int) ((left ^ roundFunction(right, round)) & halfMask);
            left = nextLeft;
            right = nextRight;
        }
        return (((long) left) << halfBits) | (right & halfMask);
    }

    private long feistelUnpermute(long value, int halfBits, long halfMask) {
        int left = (int) ((value >>> halfBits) & halfMask);
        int right = (int) (value & halfMask);
        for (int round = 5; round >= 0; round--) {
            int priorRight = left;
            int priorLeft = (int) ((right ^ roundFunction(left, round)) & halfMask);
            left = priorLeft;
            right = priorRight;
        }
        return (((long) left) << halfBits) | (right & halfMask);
    }

    public static String encode(long value) {
        BigInteger number =
                new BigInteger(1, ByteBuffer.allocate(Long.BYTES).putLong(value).array());
        StringBuilder result = new StringBuilder();
        BigInteger radix = BigInteger.valueOf(62);
        do {
            BigInteger[] parts = number.divideAndRemainder(radix);
            result.append(BASE62.charAt(parts[1].intValue()));
            number = parts[0];
        } while (number.signum() > 0);
        while (result.length() < 6) result.append('0');
        return result.reverse().toString();
    }

    private int roundFunction(int half, int round) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            byte[] digest = mac.doFinal(ByteBuffer.allocate(8).putInt(round).putInt(half).array());
            return ByteBuffer.wrap(digest).getInt();
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("HMAC-SHA256 is unavailable", exception);
        }
    }
}
