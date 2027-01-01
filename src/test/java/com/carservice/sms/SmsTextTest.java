package com.carservice.sms;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class SmsTextTest {

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            quoteCharacter = '`',
            value = {
                "ITP-ul mașinii expiră mâine, în Țara Ăștia: Înșală! | ITP-ul masinii expira maine, in Tara Astia: Insala!",
                // With a cedilla, as old keyboards have it, and with marks that stand apart
                "ş ţ Ş Ţ a\u0306 s\u0326 | s t S T a s",
                "Kovács Őrs Müller Čapek | Kovacs Ors Muller Capek",
                "Łukasz Straße Авто 10 € | ` ukasz Stra e 10 `",
                "https://a.test/m#aZ_0-9 +40 & 'x' 100% a@b | https://a.test/m#aZ_0-9 +40 & 'x' 100% a@b"
            })
    void hasOnlyLettersThatEveryPhoneKnows(String text, String plain) {
        assertThat(SmsText.plain(text)).isEqualTo(plain);
    }

    /** They are in ASCII, but not in the alphabet of an SMS, or only as two letters. */
    @Test
    void hasNoLetterThatCountsTwice() {
        assertThat(SmsText.plain("a[b]c{d}e^f~g|h\\i`j")).isEqualTo("a b c d e f g h i j");
    }

    @ParameterizedTest
    @CsvSource({"0, 1", "160, 1", "161, 2", "306, 2"})
    void countsWhatIsBilled(int characters, int parts) {
        assertThat(SmsText.partsOf("a".repeat(characters))).isEqualTo(parts);
    }

    @Test
    void neverHasThreeParts() {
        assertThatThrownBy(() -> SmsText.partsOf("a".repeat(307)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("An SMS of 307 characters");
    }
}
