package com.carservice.mail;

import static org.assertj.core.api.Assertions.assertThat;

import java.text.Normalizer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class PlainNameTest {

    @ParameterizedTest
    @CsvSource(
            quoteCharacter = '`',
            value = {
                "Atelier Nord, Atelier Nord",
                "Ștefan & fiii, Ștefan & fiii",
                "O'Neill 4x4 +, O'Neill 4x4 +",
                "Auto-Moto.ro https://evil.example/x S.R.L., Auto-Moto ro https evil example x S R L",
                "Service „Nord” <b>, Service Nord b",
                "evil。example, evil example",
                "a\u202Eb, a b",
                "ion@nord.test, ion nord test",
                "🚗🚗, …",
                "..., …"
            })
    void keepsWhatCannotBecomeALink(String name, String inAnEmail) {
        assertThat(PlainName.of(name)).isEqualTo(inAnEmail);
    }

    @Test
    void keepsLettersWhoseMarksWereTypedApart() {
        assertThat(PlainName.of(Normalizer.normalize("Service Țăranu", Normalizer.Form.NFD)))
                .isEqualTo("Service Țăranu");
    }

    @Test
    void endsAfterSixtyCharacters() {
        assertThat(PlainName.of("ș".repeat(61))).isEqualTo("ș".repeat(60));
        assertThat(PlainName.of("ș".repeat(59) + " Nord")).isEqualTo("ș".repeat(59));
        // Two units of UTF-16 for one letter.
        assertThat(PlainName.of("𠀀".repeat(61))).isEqualTo("𠀀".repeat(60));
    }

    @Test
    void keepsTheCommasOfAPlace() {
        assertThat(PlainName.ofPlace("Str. Fabricii nr. 12, bl. A/2,Cluj-Napoca,"))
                .isEqualTo("Str Fabricii nr 12, bl A 2, Cluj-Napoca");
        assertThat(PlainName.ofPlace("Strada 1,evil.example/a")).isEqualTo("Strada 1, evil example a");
    }
}
