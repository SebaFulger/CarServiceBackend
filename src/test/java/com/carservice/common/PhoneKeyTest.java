package com.carservice.common;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class PhoneKeyTest {

    /** The first four are in the comment of phone_key() in V5. */
    @ParameterizedTest
    @CsvSource({
        "+40 744 123 456, 0744123456",
        "0040744123456, 0744123456",
        "0744123456, 0744123456",
        "(0744) 123-456, 0744123456",
        "+49 151 123456, 49151123456",
        "40744, 40744"
    })
    void writesANumberInOneWay(String typed, String key) {
        assertThat(PhoneKey.of(typed)).isEqualTo(key);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "0900 123 456",
                "0906.123.456",
                "+40 900 123 456",
                "0040900123456",
                "+40 (0)900 123 456",
                "(090) 3123456"
            })
    void knowsNumbersThatCostExtra(String typed) {
        assertThat(PhoneKey.isPremium(typed)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"0744 123 456", "+40 744 900 900", "0264 090 090", "0800 123 456", "+49 900 123", "*9000"})
    void letsOtherNumbersBe(String typed) {
        assertThat(PhoneKey.isPremium(typed)).isFalse();
    }

    @Test
    void takesNoNumberForACheapOne() {
        assertThat(PhoneKey.isPremium(null)).isFalse();
    }
}
