package com.carservice.common.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.convert.ApplicationConversionService;

class AppVersionTest {

    @Test
    void comparesNumbersAndNotText() {
        assertThat(AppVersion.valueOf("1.10.0"))
                .isGreaterThan(AppVersion.valueOf("1.9.12"))
                .isGreaterThan(AppVersion.valueOf("1.9.9"))
                .isLessThan(AppVersion.valueOf("2.0.0"))
                .isLessThan(AppVersion.valueOf("1.10.1"))
                .isEqualByComparingTo(AppVersion.valueOf("01.10.0"));
    }

    @Test
    void canBeASetting() {
        assertThat(ApplicationConversionService.getSharedInstance().convert("1.4.0", AppVersion.class))
                .isEqualTo(new AppVersion(1, 4, 0));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {"", "1", "1.0", "1.0.0.0", "1.0.x", "-1.0.0", "1.0.0-beta", " 1.0.0", "1.0.9999999999", "1.0.٣"})
    void readsNothingButThreeNumbers(String text) {
        assertThat(AppVersion.parse(text)).isEmpty();
        assertThatIllegalArgumentException().isThrownBy(() -> AppVersion.valueOf(text));
    }
}
