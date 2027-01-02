package com.carservice.common.error;

import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.StringUtils;

/** @param dsn the address of a Sentry project. Nothing is reported without it. */
@ConfigurationProperties("sentry")
public record ErrorReportProperties(
        @Nullable String dsn,
        @Nullable String environment,
        @Nullable String release) {

    public boolean areOn() {
        return StringUtils.hasText(dsn);
    }
}
