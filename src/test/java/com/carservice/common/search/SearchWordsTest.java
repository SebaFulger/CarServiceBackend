package com.carservice.common.search;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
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
    @ValueSource(strings = {"%", "_", "\\", "' -- %", "..."})
    void findsNoWordInPunctuation(String text) {
        assertThat(SearchWords.in(text)).isEmpty();
    }
}
