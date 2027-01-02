package com.carservice.user;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class FitsBcryptTest {

    private final FitsBcrypt.Validator validator = new FitsBcrypt.Validator();

    @Test
    void countsBytesAndNotLetters() {
        assertThat(validator.isValid("a".repeat(72), null)).isTrue();
        assertThat(validator.isValid("a".repeat(73), null)).isFalse();
        assertThat(validator.isValid("ș".repeat(36), null)).isTrue();
        assertThat(validator.isValid("ș".repeat(36) + "a", null)).isFalse();
    }

    @Test
    void leavesAMissingPasswordToTheRequiredCheck() {
        assertThat(validator.isValid(null, null)).isTrue();
    }
}
