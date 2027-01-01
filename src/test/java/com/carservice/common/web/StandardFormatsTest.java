package com.carservice.common.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class StandardFormatsTest {

    @Test
    void readsAnIdInEitherCase() {
        assertThat(StandardFormats.uuid("0193F0A1-1111-7222-8333-444455556666"))
                .isEqualTo(new UUID(0x0193f0a111117222L, 0x8333444455556666L));
    }

    @ParameterizedTest
    @ValueSource(strings = {"1-1-1-1-1", "0193f0a1111172228333444455556666", "AZPwoREScg==", "abc"})
    void refusesOtherSpellingsOfAnId(String text) {
        assertThatThrownBy(() -> StandardFormats.uuid(text)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void readsADay() {
        assertThat(StandardFormats.date("2024-02-29")).isEqualTo(LocalDate.of(2024, 2, 29));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {"2026-02-30", "2025-02-29", "22.12.2026", "2026-12-22T00:00:00Z", "+12026-01-01", "-0044-03-15"})
    void refusesWhatIsNotADayInTheCalendar(String text) {
        assertThatThrownBy(() -> StandardFormats.date(text)).isInstanceOf(RuntimeException.class);
    }
}
