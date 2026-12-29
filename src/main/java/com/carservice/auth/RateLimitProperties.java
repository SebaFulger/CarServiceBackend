package com.carservice.auth;

import jakarta.validation.constraints.Positive;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * How often one caller may ask.
 *
 * @param accountRequestsPerHour registrations and password resets together, per IP address
 * @param signInsPerMinute per IP address, web and mobile together
 * @param refreshesPerMinute per IP address, web and mobile together
 * @param linksPerMinute per IP address, for everything behind a link from an email, and for share links
 * @param documentsPerMinute PDF, CSV and exports of a customer together, per user, or per IP address behind a share link
 * @param otherPerMinute per user, or per IP address for requests without one
 */
@Validated
@ConfigurationProperties("app.rate-limits")
record RateLimitProperties(
        @Positive int accountRequestsPerHour,
        @Positive int signInsPerMinute,
        @Positive int refreshesPerMinute,
        @Positive int linksPerMinute,
        @Positive int documentsPerMinute,
        @Positive int otherPerMinute) {}
