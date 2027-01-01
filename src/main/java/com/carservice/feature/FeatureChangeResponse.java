package com.carservice.feature;

import java.time.Instant;
import org.jspecify.annotations.Nullable;

/** @param changedBy the email of the platform admin, or null if the account is gone */
public record FeatureChangeResponse(
        boolean enabled,
        String reason,
        Instant changedAt,
        @Nullable String changedBy) {}
