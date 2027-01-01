package com.carservice.offline;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * What the copies for phones may take of the machine.
 *
 * @param copiesAtOnce how many are read and sent at the same time, for all shops together
 * @param copiesPerShop how many of those one shop can have
 * @param longestCopy after this, a phone that is still reading is cut off
 * @param turnTimeout how long a phone waits for its turn before it is told to come back later
 */
@Validated
@ConfigurationProperties("app.offline")
record OfflineProperties(
        @Positive int copiesAtOnce,
        @Positive int copiesPerShop,
        @NotNull Duration longestCopy,
        @NotNull Duration turnTimeout) {}
