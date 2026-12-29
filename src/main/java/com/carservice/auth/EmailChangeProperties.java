package com.carservice.auth;

import jakarta.validation.constraints.Positive;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/** @param perDay how many a person may ask for */
@Validated
@ConfigurationProperties("app.email-changes")
record EmailChangeProperties(@Positive int perDay) {}
