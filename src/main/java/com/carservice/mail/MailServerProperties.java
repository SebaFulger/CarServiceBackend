package com.carservice.mail;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.StringUtils;
import org.springframework.validation.annotation.Validated;

/** Checks at the start what Spring Boot would only miss when the first email is sent. */
@Validated
@ConfigurationProperties("spring.mail")
record MailServerProperties(
        @NotBlank(message = "Set SPRING_MAIL_HOST, see README.md")
        String host,

        String username,
        String password,
        Map<String, String> properties) {

    // On a derived value, because Spring Boot prints the rejected one when it refuses to start.
    @AssertTrue(message = "Set SPRING_MAIL_USERNAME and SPRING_MAIL_PASSWORD, see README.md")
    boolean isAbleToSignIn() {
        boolean needed = Boolean.parseBoolean(properties.get("mail.smtp.auth"));
        return !needed || StringUtils.hasText(username) && StringUtils.hasText(password);
    }

    @Override
    public String toString() {
        return "MailServerProperties[host=" + host + "]";
    }
}
