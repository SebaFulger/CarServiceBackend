package com.carservice.erasure;

import jakarta.validation.constraints.Positive;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/** @param customersPerDay how many a shop may erase in 24 hours, as {@link ErasureLimit} counts them */
@Validated
@ConfigurationProperties("app.erasure")
record ErasureProperties(@Positive int customersPerDay) {}
