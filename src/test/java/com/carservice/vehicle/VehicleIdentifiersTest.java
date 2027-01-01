package com.carservice.vehicle;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class VehicleIdentifiersTest {

    @ParameterizedTest
    @CsvSource({
        "cj 12 stf, CJ12STF",
        "CJ-12-STF, CJ12STF",
        "b.123.abc, B123ABC",
        "mü-ab 123, MÜAB123",
        "ț 1, Ț1",
        "' b 7 xyz ', B7XYZ"
    })
    void writesPlatesInOneWay(String typed, String stored) {
        assertThat(VehicleIdentifiers.normalisePlate(typed)).isEqualTo(stored);
    }

    @ParameterizedTest
    @CsvSource({
        "CJ12STF, CJ 12 STF",
        "B123ABC, B 123 ABC",
        "B1ABC, B1ABC",
        "XX12ABC, XX12ABC",
        "MÜAB123, MÜAB123",
        "CJ12STFX, CJ12STFX"
    })
    void givesOnlyARomanianPlateItsSpacesBack(String stored, String shown) {
        assertThat(VehicleIdentifiers.plateForPeople(stored)).isEqualTo(shown);
    }

    @Test
    void readsALetterWithASeparateAccentAsOneLetter() {
        assertThat(VehicleIdentifiers.normalisePlate("MU\u0308 AB 123")).isEqualTo("MÜAB123");
    }

    @ParameterizedTest
    @ValueSource(strings = {"B1", "b 1", "ABCDEFGH1234", "A-B-C-D-E-F-G-1-2-3-4-5"})
    void acceptsPlatesOf2To12LettersAndDigits(String typed) {
        assertThat(VehicleIdentifiers.isPlate(typed)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"B", "- -", "?!", "ABCDEFGH12345"})
    void refusesOtherPlates(String typed) {
        assertThat(VehicleIdentifiers.isPlate(typed)).isFalse();
    }

    @ParameterizedTest
    @CsvSource({
        "wvwzzz1kzaw000123, WVWZZZ1KZAW000123",
        "WVW ZZZ 1KZ AW 000123, WVWZZZ1KZAW000123",
        "WVW-ZZZ-1KZ-AW-000123, WVWZZZ1KZAW000123"
    })
    void writesVinsInOneWay(String typed, String stored) {
        assertThat(VehicleIdentifiers.normaliseVin(typed)).isEqualTo(stored);
        assertThat(VehicleIdentifiers.isVin(typed)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "WVWZZZ1KZAW00012",
                "WVWZZZ1KZAW0001234",
                "WVWZZZ1KZAW00012I",
                "WVWZZZ1KZAW00012O",
                "WVWZZZ1KZAW00012Q",
                "WVWZZZ1KZAW00012Ș",
                "WVW.ZZZ1KZAW000123"
            })
    void refusesOtherVins(String typed) {
        assertThat(VehicleIdentifiers.isVin(typed)).isFalse();
    }
}
