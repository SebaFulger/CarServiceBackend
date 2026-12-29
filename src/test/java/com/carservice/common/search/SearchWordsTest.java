package com.carservice.common.search;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class SearchWordsTest {

    @ParameterizedTest
    @ValueSource(strings = {"cj 12 stf", "cj-12-stf", " cj.12  stf ", "cj_12%stf"})
    void splitsOnEverythingThatIsNotALetterOrADigit(String text) {
        assertThat(SearchWords.in(text)).containsExactly("cj", "12", "stf");
    }

    @Test
    void keepsLettersWithDiacriticsInTheWord() {
        assertThat(SearchWords.in("Ștefan Țurcanu, Škoda")).containsExactly("Ștefan", "Țurcanu", "Škoda");
    }

    @ParameterizedTest
    @CsvSource({
        "+40744123456, 0744123456",
        "0040744123456, 0744123456",
        "40744123456, 0744123456",
        "+40 744 123 456, 0744 123 456",
        "+40-744.123.456, 0744 123 456",
        "00 40 744 123 456, 0744 123 456",
        "+4 0744 123 456, 0744 123 456",
        "+40 (0) 744 123 456, 0744 123 456",
        "40 744 123 456, 0744 123 456",
        "ana +40744, ana 0744",
        "0744 123 456, 0744 123 456"
    })
    void readsAPhoneNumberWithTheCodeOfRomaniaAsOneWithout(String typed, String words) {
        assertThat(SearchWords.in(typed)).containsExactly(words.split(" "));
    }

    @ParameterizedTest
    @ValueSource(strings = {"+49 1555 0000123", "40", "+40", "cj 40 abc", "4074412345", "407441234567", "B 100 407"})
    void leavesEveryOtherNumberAsItIs(String typed) {
        assertThat(String.join("", SearchWords.in(typed))).isEqualTo(typed.replaceAll("[ +]", ""));
    }

    @ParameterizedTest
    @ValueSource(strings = {"%", "_", "\\", "' -- %", "..."})
    void findsNoWordInPunctuation(String text) {
        assertThat(SearchWords.in(text)).isEmpty();
    }
}
