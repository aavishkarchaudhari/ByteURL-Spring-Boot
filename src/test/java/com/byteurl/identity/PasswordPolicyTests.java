package com.byteurl.identity;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.byteurl.identity.application.PasswordPolicy;
import com.byteurl.shared.ValidationException;
import org.junit.jupiter.api.Test;

class PasswordPolicyTests {

    @Test
    void acceptsInclusiveLengthBounds() {
        assertThatCode(() -> PasswordPolicy.validate("1234567890")).doesNotThrowAnyException();
        assertThatCode(() -> PasswordPolicy.validate("a".repeat(128))).doesNotThrowAnyException();
    }

    @Test
    void rejectsPasswordsOutsideLengthBounds() {
        assertThatThrownBy(() -> PasswordPolicy.validate("123456789"))
                .isInstanceOf(ValidationException.class);
        assertThatThrownBy(() -> PasswordPolicy.validate("a".repeat(129)))
                .isInstanceOf(ValidationException.class);
    }
}
