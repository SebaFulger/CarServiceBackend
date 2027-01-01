package com.carservice.sms;

import static org.assertj.core.api.Assertions.assertThat;

import com.carservice.mail.Mailer;
import com.carservice.mail.Mailers;
import java.net.URI;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import tools.jackson.databind.json.JsonMapper;

/** Half a configuration would cost shops their messages without a word. */
class SmsSettingsTest {

    private static final String TOKEN = "very-secret-token";

    @Test
    void sendsNoneWithoutAProvider() {
        application("app.sms.provider=", "app.sms.token=" + TOKEN, "app.sms.sender=CarService")
                .run(context -> assertThat(context).hasNotFailed().doesNotHaveBean(SmsGateway.class));
    }

    @Test
    void sendsThroughTheProviderThatIsSet() {
        application("app.sms.provider=smsapi", "app.sms.token=" + TOKEN, "app.sms.sender=CarService")
                .run(context -> assertThat(context).hasNotFailed().hasSingleBean(SmsApi.class));
        application("app.sms.provider=mail", "app.mail.secure=false")
                .run(context -> assertThat(context).hasNotFailed().hasSingleBean(SmsByEmail.class));
    }

    @ParameterizedTest
    @CsvSource({
        "'', CarService, APP_SMS_TOKEN and APP_SMS_SENDER",
        "very-secret-token, '', APP_SMS_TOKEN and APP_SMS_SENDER",
        "very-secret-token, ' ', APP_SMS_TOKEN and APP_SMS_SENDER",
        "very-secret-token and more, CarService, APP_SMS_TOKEN has a space",
    })
    void doesNotStartWithHalfOfTheProvider(String token, String sender, String message) {
        application("app.sms.provider=smsapi", "app.sms.token=" + token, "app.sms.sender=" + sender)
                .run(context -> assertThat(context.getStartupFailure())
                        .rootCause()
                        .hasMessageContaining(message)
                        .hasMessageNotContaining("very-secret"));
    }

    /** Somebody may have put the token into the wrong line. */
    @ParameterizedTest
    @ValueSource(strings = {TOKEN, "SMSAPI", "twilio"})
    void doesNotStartWithAProviderThatNobodyKnows(String provider) {
        application("app.sms.provider=" + provider, "app.sms.token=" + TOKEN, "app.sms.sender=CarService")
                .run(context -> assertThat(context.getStartupFailure())
                        .rootCause()
                        .hasMessageContaining("APP_SMS_PROVIDER has to be smsapi, mail or empty")
                        .hasMessageNotContaining("'" + provider + "'")
                        .hasMessageNotContaining("very-secret"));
    }

    @Test
    void doesNotStartWithTheStandInOnAServer() {
        application("app.sms.provider=mail", "app.mail.secure=true")
                .run(context -> assertThat(context.getStartupFailure())
                        .rootCause()
                        .hasMessageContaining("APP_SMS_PROVIDER can be mail only where APP_MAIL_SECURE is false"));
    }

    @Test
    void doesNotNameTheTokenAsText() {
        var settings = new SmsProperties(
                "smsapi",
                TOKEN,
                "CarService",
                URI.create("https://a.test"),
                Duration.ofSeconds(1),
                Duration.ofSeconds(1));

        assertThat(settings).hasToString("SmsProperties[provider=smsapi]");
        assertThat(new SmsApi(settings, new JsonMapper()).toString()).doesNotContain(TOKEN);
    }

    private static ApplicationContextRunner application(String... settings) {
        return new ApplicationContextRunner()
                .withUserConfiguration(Settings.class)
                .withPropertyValues(
                        "app.mail.secure=true",
                        "app.sms.url=https://api.example.test",
                        "app.sms.connect-timeout=5s",
                        "app.sms.timeout=10s")
                .withPropertyValues(settings);
    }

    @EnableConfigurationProperties(SmsProperties.class)
    @Import(SmsConfig.class)
    private static class Settings {

        @Bean
        JsonMapper json() {
            return new JsonMapper();
        }

        @Bean
        Mailer mailer() {
            return Mailers.to(1);
        }
    }
}
