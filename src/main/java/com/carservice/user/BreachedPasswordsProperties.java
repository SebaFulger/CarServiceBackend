package com.carservice.user;

import jakarta.validation.constraints.NotNull;
import java.net.URI;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties("app.breached-passwords")
record BreachedPasswordsProperties(
        boolean enabled, @NotNull URI url, @NotNull Duration timeout) {}
