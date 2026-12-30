package com.carservice.requestkey;

import jakarta.validation.constraints.Positive;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/** @param perDay how many new ones a shop may use */
@Validated
@ConfigurationProperties("app.request-keys")
record RequestKeyProperties(@Positive int perDay) {}
