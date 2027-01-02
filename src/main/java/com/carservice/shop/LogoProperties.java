package com.carservice.shop;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.unit.DataSize;
import org.springframework.validation.annotation.Validated;

/**
 * @param maxPixels of each side of the file that is sent
 * @param openTimeout how long it may take to open that file
 */
@Validated
@ConfigurationProperties("app.logo")
record LogoProperties(
        @NotNull DataSize maxSize,
        @Positive int maxPixels,
        @NotNull Duration openTimeout) {}
