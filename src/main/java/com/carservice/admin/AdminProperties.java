package com.carservice.admin;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * @param sessionLifetime after this an admin has to sign in again
 * @param signInsPerMinute per IP address
 * @param requestsPerMinute per admin
 */
@Validated
@ConfigurationProperties("app.admin")
record AdminProperties(
        @NotNull Duration sessionLifetime,
        @Positive int signInsPerMinute,
        @Positive int requestsPerMinute) {}
