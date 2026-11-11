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
    private static final String BASE62 =
            "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz";
    private static final long HALF_MASK = 0xffff_ffffL;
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

    public long scramble(long value) {
        int left = (int) (value >>> 32);
        int right = (int) value;
        for (int round = 0; round < 6; round++) {
            int nextLeft = right;
            int nextRight = left ^ roundFunction(right, round);
            left = nextLeft;
            right = nextRight;
        }
        return ((long) left << 32) | (right & HALF_MASK);
    }

    public long unscramble(long value) {
        int left = (int) (value >>> 32);
        int right = (int) value;
        for (int round = 5; round >= 0; round--) {
            int priorRight = left;
            int priorLeft = right ^ roundFunction(left, round);
            left = priorLeft;
            right = priorRight;
        }
        return ((long) left << 32) | (right & HALF_MASK);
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
        while (result.length() < 7) result.append('0');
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
