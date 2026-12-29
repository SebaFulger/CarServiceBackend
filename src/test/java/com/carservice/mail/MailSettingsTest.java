package com.carservice.mail;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/** A server without them would look healthy, and nobody could register. */
class MailSettingsTest {

    private static final List<String> COMPLETE = List.of(
            "spring.mail.host=smtp.example.ro",
            "spring.mail.username=carservice",
            "spring.mail.password=very-secret",
            "spring.mail.properties.mail.smtp.auth=true",
            "app.mail.from=CarService <no-reply@example.ro>",
            "app.mail.support=ajutor@example.ro",
            "app.mail.per-hour-and-address=3",
            "app.site.url=https://example.ro");

    @Test
    void startsWithAllOfThem() {
        application(COMPLETE).run(context -> assertThat(context).hasNotFailed());
    }

    @ParameterizedTest
    @CsvSource({
        "spring.mail.host, SPRING_MAIL_HOST",
        "spring.mail.username, SPRING_MAIL_USERNAME and SPRING_MAIL_PASSWORD",
        "spring.mail.password, SPRING_MAIL_USERNAME and SPRING_MAIL_PASSWORD",
        "app.mail.from, APP_MAIL_FROM",
        "app.mail.support, APP_MAIL_SUPPORT",
        "app.site.url, APP_SITE_URL"
    })
    void saysWhichOneIsMissing(String missing, String variables) {
        List<String> settings = new ArrayList<>(COMPLETE);
        settings.removeIf(setting -> setting.startsWith(missing));
        settings.add(missing + "=");

        application(settings)
                .run(context -> assertThat(context.getStartupFailure())
                        .rootCause()
                        .hasMessageContaining("Set " + variables)
                        .hasMessageNotContaining("very-secret"));
    }

    @Test
    void needsNoPasswordWhereTheMailServerAsksForNone() {
        application(List.of(
                        "spring.mail.host=localhost",
                        "spring.mail.properties.mail.smtp.auth=false",
                        "app.mail.from=no-reply@example.ro",
                        "app.mail.support=ajutor@example.ro",
                        "app.mail.per-hour-and-address=3",
                        "app.site.url=http://localhost:8480"))
                .run(context -> assertThat(context).hasNotFailed());
    }

    @ParameterizedTest
    @ValueSource(strings = {"example.ro", "https://example.ro/", "https://example.ro/app", "ftp://example.ro"})
    void refusesAnAddressThatWouldBreakTheLinks(String url) {
        List<String> settings = new ArrayList<>(COMPLETE);
        settings.add("app.site.url=" + url);

        application(settings).run(context -> assertThat(context).hasFailed());
    }

    private static ApplicationContextRunner application(List<String> settings) {
        return new ApplicationContextRunner()
                .withUserConfiguration(Settings.class)
                .withPropertyValues(settings.toArray(String[]::new));
    }

    @EnableConfigurationProperties({MailServerProperties.class, MailProperties.class, SiteProperties.class})
    private static class Settings {}
}
