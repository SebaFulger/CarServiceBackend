package com.carservice.document;

import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.common.Language;
import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class DocumentTextsTest {

    private final Wording romanian = new DocumentTexts().in(Language.RO);
    private final Wording english = new DocumentTexts().in(Language.EN);

    /** A text that is missing in a file stops the application, so none can be here. */
    @ParameterizedTest
    @EnumSource
    void hasEveryTextInBothLanguages(DocumentText text) {
        // With a cedilla instead of a comma, which some fonts show from another one.
        assertThat(romanian.of(text)).isNotBlank().doesNotContainPattern("[şţŞŢ]");
        assertThat(english.of(text)).isNotBlank().isASCII();
    }

    @Test
    void writesNumbersAndDaysAsTheirReadersDo() {
        var amount = new BigDecimal("1234567.50");
        var day = LocalDate.of(2026, 9, 5);

        assertThat(romanian.amount(amount)).isEqualTo("1.234.567,50");
        assertThat(english.amount(amount)).isEqualTo("1,234,567.50");
        assertThat(romanian.quantity(new BigDecimal("1500.250"))).isEqualTo("1500,25");
        assertThat(english.quantity(new BigDecimal("1500.000"))).isEqualTo("1500");
        assertThat(romanian.kilometres(125_000)).isEqualTo("125.000 km");
        assertThat(romanian.day(day)).isEqualTo("05.09.2026");
        assertThat(english.day(day)).isEqualTo("5 Sep 2026");
    }
}
