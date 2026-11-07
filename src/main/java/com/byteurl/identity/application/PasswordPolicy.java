package com.byteurl.identity.application;

import com.byteurl.shared.ValidationException;

public final class PasswordPolicy {

    private static final int MIN_LENGTH = 10;
    private static final int MAX_LENGTH = 128;

    private PasswordPolicy() {}

    public static void validate(String password) {
        int length = password.codePointCount(0, password.length());
        if (length < MIN_LENGTH || length > MAX_LENGTH) {
            throw new ValidationException(
                    "PASSWORD_INVALID", "Password must be between 10 and 128 characters.");
        }
    }
}
