package com.carservice.push;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import java.net.URI;
import java.time.Duration;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.StringUtils;
import org.springframework.validation.annotation.Validated;

/**
 * The keys for messages to phones. Without those of a platform nothing is sent to it, and everything else works.
 *
 * @param timeout for each request to Apple or Google
 */
@Validated
@ConfigurationProperties("app.push")
record PushProperties(
        @NotNull @Valid Apns apns,
        @NotNull @Valid Fcm fcm,
        @NotNull Duration timeout) {

    /**
     * @param key the content of the .p8 file from Apple, in one line
     * @param topic the name of the app, such as ro.carservice.app
     */
    record Apns(
            @Nullable String key,
            @Nullable String keyId,
            @Nullable String teamId,
            @Nullable String topic,
            @NotNull URI host) {

        boolean isConfigured() {
            return StringUtils.hasText(key);
        }

        // On a derived value, because Spring Boot prints the rejected one when it refuses to start.
        @AssertTrue(message = "Set all of APP_PUSH_APNS_KEY, _KEY_ID, _TEAM_ID and _TOPIC or none, see README.md")
        boolean isCompleteOrAbsent() {
            long set = Stream.of(key, keyId, teamId, topic)
                    .filter(StringUtils::hasText)
                    .count();
            return set == 0 || set == 4;
        }

        @Override
        public String toString() {
            return "Apns[topic=" + topic + "]";
        }
    }

    /** @param credentials the service account of the Firebase project, as JSON in one line */
    record Fcm(@Nullable String credentials, @NotNull URI host) {

        boolean isConfigured() {
            return StringUtils.hasText(credentials);
        }

        @Override
        public String toString() {
            return "Fcm[configured=" + isConfigured() + "]";
        }
    }
}
