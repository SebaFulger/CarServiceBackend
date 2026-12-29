package com.carservice.mail;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * @param from the sender, such as {@code CarService <no-reply@example.ro>}
 * @param perHourAndAddress how many emails of one kind an address gets, see {@link EmailKind}
 */
@Validated
@ConfigurationProperties("app.mail")
record MailProperties(
        @NotBlank(message = "Set APP_MAIL_FROM, see README.md")
        String from,

        @Positive int perHourAndAddress) {}
