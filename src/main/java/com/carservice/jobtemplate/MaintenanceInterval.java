package com.carservice.jobtemplate;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.jspecify.annotations.Nullable;

/** How often work comes back, whichever is reached first. The same in a request and in an answer. */
public record MaintenanceInterval(
        @Nullable @Min(500) @Max(500_000) Integer intervalKm,
        @Nullable @Min(1) @Max(240) Integer intervalMonths) {

    /** Of work that nobody is reminded of. */
    public static final MaintenanceInterval NONE = new MaintenanceInterval(null, null);
}
