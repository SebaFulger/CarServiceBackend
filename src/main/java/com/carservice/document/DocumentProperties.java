package com.carservice.document;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.unit.DataSize;
import org.springframework.validation.annotation.Validated;

/**
 * What documents may take of the machine.
 *
 * @param pdfsAtOnce how many are drawn at the same time, for all shops together
 * @param pdfsPerShop how many of those one shop can have, so that it cannot keep all others waiting
 * @param exportsAtOnce how many CSV files are read and sent at the same time, for all shops together
 * @param exportsPerShop how many of those one shop can have
 * @param longestExport after this, a client that is still reading is cut off
 * @param turnTimeout how long a request waits for its turn before it is told to come back later
 * @param logoTimeout how long a PDF waits for the storage before it goes without the logo
 * @param maxLogoSize of the stored file
 */
@Validated
@ConfigurationProperties("app.documents")
record DocumentProperties(
        @Positive int pdfsAtOnce,
        @Positive int pdfsPerShop,
        @Positive int exportsAtOnce,
        @Positive int exportsPerShop,
        @NotNull Duration longestExport,
        @NotNull Duration turnTimeout,
        @NotNull Duration logoTimeout,
        @NotNull DataSize maxLogoSize) {}
