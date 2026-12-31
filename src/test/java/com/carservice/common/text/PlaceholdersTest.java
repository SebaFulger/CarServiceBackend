package com.carservice.common.text;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import java.util.Map;
import org.junit.jupiter.api.Test;

class PlaceholdersTest {

    @Test
    void fillsInValuesAndKeepsEachInItsLine() {
        assertThat(Placeholders.fill(
                        "The shop \"{shop}\" at {site}.\n",
                        Map.of("shop", "Nord\r\n\n$1 {site}", "site", "https://nord.test")))
                .isEqualTo("The shop \"Nord $1 {site}\" at https://nord.test.\n");
    }

    @Test
    void refusesATextWithAHole() {
        assertThatIllegalStateException()
                .isThrownBy(() -> Placeholders.fill("{site}#{token}", Map.of("site", "x")))
                .withMessageContaining("{token}");
    }
}
