package com.carservice.audit;

import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * What the log says about one field of something at one moment.
 *
 * @param before null if it was empty
 * @param after null if it is empty since
 */
public record PastChange(
        UUID subject, @Nullable String before, @Nullable String after, Instant at) {}
