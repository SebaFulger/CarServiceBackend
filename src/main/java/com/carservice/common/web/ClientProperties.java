package com.carservice.common.web;

import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/** @param minimum the oldest version of the phone apps that is let in, for both systems */
@Validated
@ConfigurationProperties("app.clients")
record ClientProperties(@NotNull AppVersion minimum) {}
