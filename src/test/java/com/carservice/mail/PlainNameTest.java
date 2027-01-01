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

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            value = {
                "Auto Popescu                              | Auto Popescu",
                "Service Auto 24/7                         | Service Auto 24 7",
                "Auto 2000                                 | Auto 2000",
                "Auto 1990 SRL                             | Auto 1990 SRL",
                "Auto 1989                                 | Auto",
                "Auto 2100                                 | Auto",
                "Auto 20-00                                | Auto",
                "Auto 20005                                | Auto",
                "Auto 2000/24                              | Auto",
                "2021 234 567 sunati                       | sunati",
                "Auto 2000 sunati 2001                     | Auto sunati",
                "Auto 2000 sunati 0744123456               | Auto sunati",
                "Ulei 5W-30                                | Ulei 5W-30",
                "Revizie 60000 km                          | Revizie",
                "Revizie 60.000km filtre                   | Revizie filtre",
                "Revizie 60000 kmz                         | Revizie kmz",
                "Revizie 60 000                            | Revizie",
                "Distribuție 1.9 TDI                       | Distribuție 1 9 TDI",
                "Schimb ulei și filtre la 2 ani            | Schimb ulei și filtre la 2 ani",
                "contul BLOCAT sunati urgent 0900 123 456  | contul BLOCAT sunati urgent",
                "Sunați 0-9-0-0-1-2-3-4-5-6 acum           | Sunați acum",
                "Sunați 0.9/0 (0) 1234 acum                | Sunați acum",
                "0900123456                                | …",
                "contul BLOCAT sunati urgent pentru bani   | contul BLOCAT sunati urgent",
                "Schimb de ulei și filtru de aer           | Schimb de ulei și filtru de",
                "Schimb de ulei și filtre noi 24           | Schimb de ulei și filtre noi",
                "Schimb de ulei și filtru, aer x           | Schimb de ulei și filtru aer x",
                "A Distribuțiecucureaetanșăcumpletă        | A Distribuțiecucureaetanșăcump"
            })
    void leavesNoPhoneNumberInWhatStrangersGet(String typed, String shown) {
        assertThat(PlainName.toStrangers(typed, 30)).isEqualTo(shown);
    }
}
