package com.carservice.mail;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/** @param url where the web app is. The start of every link, because a request could claim to be anywhere. */
@Validated
@ConfigurationProperties("app.site")
public record SiteProperties(
        @NotNull(message = HOW_TO_SET_IT) @Pattern(regexp = "https?://[^\\s/]+", message = HOW_TO_SET_IT)
        String url) {

    private static final String HOW_TO_SET_IT =
            "Set APP_SITE_URL to the address of the web app, such as https://example.ro, without a path";
}
