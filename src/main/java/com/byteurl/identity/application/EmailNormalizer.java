package com.byteurl.identity.application;

public final class EmailNormalizer {

    private EmailNormalizer() {}

    public static String normalize(String email) {
        return email.trim().toLowerCase(java.util.Locale.ROOT);
    }
}
