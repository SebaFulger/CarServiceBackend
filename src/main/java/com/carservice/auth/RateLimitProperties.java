package com.carservice.auth;

import jakarta.validation.constraints.Positive;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * How often one caller may ask.
 *
 * @param registrationsPerHour per IP address
 * @param signInsPerMinute per IP address, web and mobile together
 * @param refreshesPerMinute per IP address, web and mobile together
 * @param otherPerMinute per user, or per IP address for requests without one
 */
@Validated
@ConfigurationProperties("app.rate-limits")
record RateLimitProperties(
        @Positive int registrationsPerHour,
        @Positive int signInsPerMinute,
        @Positive int refreshesPerMinute,
        @Positive int otherPerMinute) {}
