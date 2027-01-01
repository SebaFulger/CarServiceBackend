package com.carservice.common.web;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class InputTextTest {

    @Test
    void dropsTheSpaceAroundTextAndKeepsTheSpaceInside() {
        assertThat(InputText.trimToNull(" \t Ștefan  Țurcanu \n")).isEqualTo("Ștefan  Țurcanu");
    }

    @Test
    void dropsNonBreakingSpacesFromPastedText() {
        assertThat(InputText.trimToNull("\u00a0Dacia\u202f")).isEqualTo("Dacia");
    }

    /** A space without width, a soft hyphen, a mark without its letter, and letters that are drawn as nothing. */
    @ParameterizedTest
    @ValueSource(
            strings = {
                "\u200b",
                " \u200b \u200d",
                "\ufeff",
                "\u00ad",
                "\u2060",
                "\u202e",
                "\u0301",
                "\ufe0f",
                "\u3164",
                "\u2800"
            })
    void countsTextInWhichNothingCanBeSeenAsLeftOut(String invisible) {
        assertThat(InputText.trimToNull(invisible)).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"1", "-", "李", "🚗", "👨\u200d🔧", "S\u0326", "\u200bAna"})
    void keepsEverythingThatCanBeSeenAsItIs(String visible) {
        assertThat(InputText.trimToNull(visible)).isEqualTo(visible);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "\t\n", "\u00a0"})
    void countsBlankTextAsLeftOut(String blank) {
        assertThat(InputText.trimToNull(blank)).isNull();
    }
}
