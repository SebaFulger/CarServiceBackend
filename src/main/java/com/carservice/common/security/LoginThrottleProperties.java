package com.carservice.common.security;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * When guessing passwords locks an email.
 *
 * @param maxAttempts wrong passwords before the lock
 * @param lockDuration how long the lock lasts, and how long an attempt counts
 */
@Validated
@ConfigurationProperties("app.login-throttle")
record LoginThrottleProperties(
        @Positive int maxAttempts, @NotNull Duration lockDuration) {}
