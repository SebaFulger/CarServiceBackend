package com.carservice.common.error;

import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** @param dsn the address of a Sentry project. Nothing is reported without it. */
@ConfigurationProperties("sentry")
record ErrorReportProperties(
        @Nullable String dsn,
        @Nullable String environment,
        @Nullable String release) {}
