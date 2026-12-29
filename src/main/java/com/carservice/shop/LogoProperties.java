package com.carservice.shop;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.unit.DataSize;
import org.springframework.validation.annotation.Validated;

/** @param maxPixels of each side */
@Validated
@ConfigurationProperties("app.logo")
record LogoProperties(@NotNull DataSize maxSize, @Positive int maxPixels) {}
