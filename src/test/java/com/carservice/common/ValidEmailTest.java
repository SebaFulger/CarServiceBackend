package com.carservice.common;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ValidEmailTest {

    private final ValidEmail.Validator validator = new ValidEmail.Validator();

    @ParameterizedTest
    @ValueSource(
            strings = {
                "ana@nord.test",
                "ANA.Pop@Nord.Test",
                "o'brien+x@xn--main-0fb3m.ro",
                "a_b-c@sub.domain-with-hyphens.example",
                "1@2.ro"
            })
    void acceptsWhatEveryMailServerTakes(String email) {
        assertThat(validator.isValid(email, null)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "fără@exemplu.ro",
                "ana@mașină.ro",
                "ana@localhost",
                "ana",
                "@nord.test",
                "ana@",
                ".ana@nord.test",
                "ana..pop@nord.test",
                "ana@-nord.test",
                "ana@nord-.test",
                "ana@nord.1",
                "ana@nord.test.",
                "\"ana pop\"@nord.test",
                "ana@[127.0.0.1]",
                "ana@nord.test\n"
            })
    void refusesTheRest(String email) {
        assertThat(validator.isValid(email, null)).isFalse();
    }

    @Test
    void allowsSixtyFourCharactersBeforeTheAt() {
        assertThat(validator.isValid("a".repeat(64) + "@nord.test", null)).isTrue();
        assertThat(validator.isValid("a".repeat(65) + "@nord.test", null)).isFalse();
    }

    /** Its length is refused by another rule. */
    @Test
    void doesNotReadAnAddressThatIsTooLong() {
        assertThat(validator.isValid("ana@" + "a.".repeat(20_000) + "!", null)).isTrue();
    }
}
