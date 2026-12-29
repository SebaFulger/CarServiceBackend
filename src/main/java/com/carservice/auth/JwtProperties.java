package com.carservice.auth;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Settings for access tokens. The first key signs, all of them verify, so a key can be replaced without signing
 * anyone out.
 */
@Validated
@ConfigurationProperties("app.jwt")
record JwtProperties(
        @NotBlank String issuer,
        @NotNull Duration accessTokenLifetime,

        @NotEmpty(message = "Set APP_JWT_KEYS_0_ID and APP_JWT_KEYS_0_SECRET, see README.md")
        List<@Valid Key> keys) {

    // The application would start, but not know which of them signs, and every sign-in would fail.
    @AssertTrue(message = "Two keys have the same APP_JWT_KEYS_<n>_ID. A new key needs a new name, see README.md")
    boolean isEveryNameUsedOnce() {
        return keys == null || keys.stream().map(Key::id).distinct().count() == keys.size();
    }

    /** @param secret at least 256 random bits, in Base64 */
    record Key(@NotBlank String id, String secret) {

        private static final int MIN_BYTES = 32;

        // On a derived value, because Spring Boot prints the rejected one when it refuses to start.
        @AssertTrue(message = "The secret of this key needs at least 256 bits, in Base64, see README.md")
        boolean isStrong() {
            try {
                return secret != null && secretBytes().length >= MIN_BYTES;
            } catch (IllegalArgumentException e) {
                return false;
            }
        }

        byte[] secretBytes() {
            return Base64.getDecoder().decode(secret);
        }

        @Override
        public String toString() {
            return "Key[id=" + id + "]";
        }
    }
}
