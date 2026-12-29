package com.carservice.document;

import com.carservice.common.openapi.UnlessSent;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import java.util.UUID;

record CreateShareLinkRequest(
        @NotNull UUID vehicleId,
        UUID serviceRecordId,

        @Min(1) @Max(90) @UnlessSent(DEFAULT_DAYS) Integer expiresInDays) {

    private static final int DEFAULT_DAYS = 30;

    Duration lifetime() {
        return Duration.ofDays(expiresInDays == null ? DEFAULT_DAYS : expiresInDays);
    }
}
