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

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "\t\n", "\u00a0"})
    void countsBlankTextAsLeftOut(String blank) {
        assertThat(InputText.trimToNull(blank)).isNull();
    }
}
