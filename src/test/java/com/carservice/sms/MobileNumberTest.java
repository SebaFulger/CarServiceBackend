package com.carservice.sms;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class MobileNumberTest {

    @ParameterizedTest
    @ValueSource(
            strings = {
                "0744123456",
                "0744 123 456",
                "0744.123.456",
                "0744-123-456",
                "0744/123456",
                "(0744) 123 456",
                "+40744123456",
                "+40 744 123 456",
                "+4 0744 123 456",
                "0040 744 123 456",
                "+40 (0)744 123 456",
                "0040(0)744123456",
                "+40 (0)744 123 456 / 0264 123 456",
                "40744123456",
                // The first mobile one of two
                "0744 123 456 / 0745 111 222",
                "0744123456/0745111222",
                "0744/123456 / 0745/111222",
                "0744 123 456, 0745 111 222",
                "0744123456;0745111222",
                "0744123456|0745111222",
                "0744 123 456 sau 0745 111 222",
                "0744 123 456 or 0745 111 222",
                "0744 123 456 0745 111 222",
                "0264 123 456 / 0744 123 456",
                "+49 171 1234567 / +40 744 123 456"
            })
    void isTheSameHoweverPeopleWriteIt(String typed) {
        assertThat(MobileNumber.find(typed)).contains("+40744123456");
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                // Landlines, and numbers that cost extra
                "0264 123 456",
                "+40 264 123 456",
                "021 312 34 56",
                "0900 900 900",
                // Abroad
                "+49 171 1234567",
                "+373 69 123 456",
                "+44 7441 234567",
                "0049 7441 234567",
                // Too short, too long, or two at once
                "744 123 456",
                "0744 123 45",
                "0744 123 4567",
                "0744 123 456 / 57",
                "0744 123 456 7",
                "0744+123456",
                "+++++"
            })
    void isNoneThatCannotGetAnSms(String typed) {
        assertThat(MobileNumber.find(typed)).isEmpty();
    }
}
