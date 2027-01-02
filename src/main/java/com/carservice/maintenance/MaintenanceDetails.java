package com.carservice.maintenance;

import com.carservice.jobtemplate.MaintenanceInterval;
import java.time.LocalDate;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** What people enter about the maintenance of a vehicle, for the log. */
record MaintenanceDetails(
        @Nullable UUID jobTemplateId,
        @Nullable Integer intervalKm,
        @Nullable Integer intervalMonths,
        @Nullable LocalDate doneOn,
        @Nullable Integer doneKm) {

    /** @param elsewhere what another shop did last, null for nothing */
    static MaintenanceDetails of(UUID jobTemplateId, MaintenanceInterval interval, @Nullable WorkType elsewhere) {
        return new MaintenanceDetails(
                jobTemplateId,
                interval.intervalKm(),
                interval.intervalMonths(),
                elsewhere == null ? null : elsewhere.getDoneOn(),
                elsewhere == null ? null : elsewhere.getDoneKm());
    }

    /** The log leaves out what stays the same. Then nobody could tell which maintenance has changed. */
    MaintenanceDetails withoutType() {
        return new MaintenanceDetails(null, intervalKm, intervalMonths, doneOn, doneKm);
    }
}
