package com.carservice.common;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class PhoneNumbersTest {

    @ParameterizedTest
    @CsvSource(
            delimiter = '=',
            value = {
                "0744 123 456 = 0744123456",
                "+40 744 123 456 = +40744123456",
                "+40 (0)744 123 456 = 0744123456",
                "0264/123.456 = 0264123456",
                "+49 171 1234567 = +491711234567",
                "0744 123 456 / 0745 111 222 = 0744123456",
                "0744123456/0745111222 = 0744123456",
                "0744/123456 / 0745/111222 = 0744123456",
                "0744 123 456, 0745 111 222 = 0744123456",
                "0744123456;0745111222 = 0744123456",
                "0744123456|0745111222 = 0744123456",
                "0744 123 456 sau 0745 111 222 = 0744123456",
                "0744 123 456 or 0745 111 222 = 0744123456",
                "0744 123 456 0745 111 222 = 0744123456",
                "07441234560745111222 = 0744123456",
                "0264 123 456 / 57 = 0264123456",
                "+49 171 1234567 / 0744 123 456 = +491711234567",
                "12 0744 123 456 = 0744123456",
                // Short, or with a digit too much or too little
                "021 9451 = 0219451",
                "0219451 / 0219452 = 0219451",
                "0744 123 45 = 074412345",
                "0744 123 4567 = 07441234567"
            })
    void findsTheFirstThatSomebodyCanCall(String field, String number) {
        assertThat(PhoneNumbers.firstToCall(field)).contains(number);
    }

    /** Somebody would dial a row of digits that is no number. */
    @ParameterizedTest
    @ValueSource(strings = {"-----", "112", "1234 5678 9012 3456 7890", "000000000000000000000000000000"})
    void findsNoneIfNothingCanBeOne(String field) {
        assertThat(PhoneNumbers.firstToCall(field)).isEmpty();
    }
}
