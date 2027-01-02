package com.carservice.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Base64;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class JwtPropertiesTest {

    private final ApplicationContextRunner application = new ApplicationContextRunner()
            .withUserConfiguration(Settings.class)
            .withPropertyValues("app.jwt.issuer=carservice", "app.jwt.access-token-lifetime=15m");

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

    @Test
    void stopsTheApplicationWithoutAKeyAndSaysWhatToSet() {
        application.run(context -> assertThat(context.getStartupFailure())
                .rootCause()
                .hasMessageContaining("Set APP_JWT_KEYS_0_ID and APP_JWT_KEYS_0_SECRET"));
    }

    @Test
    void stopsTheApplicationOverAWeakKeyWithoutPrintingIt() {
        String weak = keyOf(31).secret();

        application
                .withPropertyValues("app.jwt.keys[0].id=k1", "app.jwt.keys[0].secret=" + weak)
                .run(context -> assertThat(context.getStartupFailure())
                        .rootCause()
                        .hasMessageContaining("at least 256 bits")
                        .hasMessageNotContaining(weak));
    }

    /** It would start and look healthy, but could not choose a key to sign with, and nobody could sign in. */
    @Test
    void stopsTheApplicationWhenTwoKeysHaveOneNameWithoutPrintingThem() {
        String current = keyOf(32).secret();
        String previous = keyOf(33).secret();

        application
                .withPropertyValues(
                        "app.jwt.keys[0].id=2026-12",
                        "app.jwt.keys[0].secret=" + current,
                        "app.jwt.keys[1].id=2026-12",
                        "app.jwt.keys[1].secret=" + previous)
                .run(context -> assertThat(context.getStartupFailure())
                        .rootCause()
                        .hasMessageContaining("Two keys have the same APP_JWT_KEYS_<n>_ID")
                        .hasMessageNotContainingAny(current, previous));
    }

    @Test
    void startsWithTwoKeysOfDifferentNames() {
        application
                .withPropertyValues(
                        "app.jwt.keys[0].id=2026-12-29",
                        "app.jwt.keys[0].secret=" + keyOf(32).secret(),
                        "app.jwt.keys[1].id=2026-12-01",
                        "app.jwt.keys[1].secret=" + keyOf(33).secret())
                .run(context -> assertThat(context).hasNotFailed());
    }

    @Test
    void startsWithAStrongKey() {
        application
                .withPropertyValues(
                        "app.jwt.keys[0].id=k1",
                        "app.jwt.keys[0].secret=" + keyOf(32).secret())
                .run(context -> assertThat(context).hasNotFailed());
    }

    @EnableConfigurationProperties(JwtProperties.class)
    private static class Settings {}

    private static JwtProperties.Key keyOf(int bytes) {
        return new JwtProperties.Key("k1", Base64.getEncoder().encodeToString(new byte[bytes]));
    }
}
