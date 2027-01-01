package com.carservice.auth;

import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * How long people stay signed in (ADR 0002).
 *
 * @param idleTimeout how long a session lasts without use
 * @param maxAge how long it lasts at most
 * @param refreshRetryWindow how long a used refresh token may be sent again after a lost response
 * @param secureCookies off only in the local profile: Safari may drop secure cookies on http://localhost
 */
@Validated
@ConfigurationProperties("app.session")
record SessionProperties(
        @NotNull Duration idleTimeout,
        @NotNull Duration maxAge,
        @NotNull Duration refreshRetryWindow,
        boolean secureCookies) {}
