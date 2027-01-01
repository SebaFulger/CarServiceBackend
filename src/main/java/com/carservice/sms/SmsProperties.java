package com.carservice.sms;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import java.net.URI;
import java.time.Duration;
import java.util.Set;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.StringUtils;
import org.springframework.validation.annotation.Validated;

/**
 * Every rule is about a derived value, because Spring Boot prints the rejected one when it refuses to start.
 *
 * @param provider {@code smsapi}, {@code mail} for the stand-in, or empty for no SMS
 * @param sender the name that is registered with the provider
 * @param connectTimeout for reaching the provider
 * @param timeout for its whole answer
 */
@Validated
@ConfigurationProperties("app.sms")
record SmsProperties(
        @NotNull String provider,
        @Nullable String token,
        @Nullable String sender,
        @NotNull URI url,
        @NotNull Duration connectTimeout,
        @NotNull Duration timeout) {

    static final String SMSAPI = "smsapi";
    static final String MAIL = "mail";

    private static final Pattern VISIBLE = Pattern.compile("[!-~]*");

    @AssertTrue(message = "APP_SMS_PROVIDER has to be smsapi, mail or empty, see README.md")
    boolean isOfAKnownProvider() {
        return Set.of(SMSAPI, MAIL, "").contains(provider);
    }

    @AssertTrue(message = "Set APP_SMS_TOKEN and APP_SMS_SENDER, see README.md")
    boolean isComplete() {
        return !provider.equals(SMSAPI) || StringUtils.hasText(token) && StringUtils.hasText(sender);
    }

    /** The HTTP client refuses a space or the end of a line in a header, and quotes the whole token when it does. */
    @AssertTrue(message = "APP_SMS_TOKEN has a space or another character that no token has")
    boolean isWithAPossibleToken() {
        return !provider.equals(SMSAPI)
                || token == null
                || VISIBLE.matcher(token).matches();
    }

    @Override
    public String toString() {
        return "SmsProperties[provider=" + provider + "]";
    }
}
