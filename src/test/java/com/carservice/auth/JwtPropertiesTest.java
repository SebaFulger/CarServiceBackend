package com.carservice.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Base64;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class JwtPropertiesTest {

    @Test
    void asksForAtLeast256Bits() {
        assertThat(keyOf(31).isStrong()).isFalse();
        assertThat(keyOf(32).isStrong()).isTrue();
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "this is long enough but it is not base64 at all"})
    void refusesASecretItCannotRead(String secret) {
        assertThat(new JwtProperties.Key("k1", secret).isStrong()).isFalse();
    }

    @Test
    void keepsTheSecretOutOfItsText() {
        JwtProperties.Key key = keyOf(32);

        assertThat(key.toString()).contains("k1").doesNotContain(key.secret());
    }

    private static JwtProperties.Key keyOf(int bytes) {
        return new JwtProperties.Key("k1", Base64.getEncoder().encodeToString(new byte[bytes]));
    }
}
