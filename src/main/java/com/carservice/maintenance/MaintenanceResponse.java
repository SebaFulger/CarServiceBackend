package com.carservice.maintenance;

import com.carservice.jobtemplate.JobTemplateSummary;
import java.time.LocalDate;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * @param lastDoneOn null if no work of this type is left and the vehicle keeps its own interval for the next one
 * @param lastServiceRecordId null if another shop did it
 * @param dueOn null if there are only kilometres, and nobody can say when the vehicle has gone that far
 * @param estimated whether that day comes from the kilometres and not from the months
 */
record MaintenanceResponse(
        JobTemplateSummary jobTemplate,
        @Nullable Integer intervalKm,
        @Nullable Integer intervalMonths,
        boolean ownInterval,
        @Nullable LocalDate lastDoneOn,
        @Nullable Integer lastDoneKm,
        @Nullable UUID lastServiceRecordId,
        @Nullable LocalDate nextDueOn,
        @Nullable Integer nextDueKm,
        @Nullable LocalDate dueOn,
        boolean estimated,
        int version) {

    /** For the query. */
    MaintenanceResponse(
            UUID jobTemplateId,
            String name,
            @Nullable Integer intervalKm,
            @Nullable Integer intervalMonths,
            boolean ownInterval,
            @Nullable LocalDate lastDoneOn,
            @Nullable Integer lastDoneKm,
            @Nullable UUID lastServiceRecordId,
            @Nullable LocalDate nextDueOn,
            @Nullable Integer nextDueKm,
            @Nullable LocalDate dueOn,
            int version) {
        this(
                new JobTemplateSummary(jobTemplateId, name),
                intervalKm,
                intervalMonths,
                ownInterval,
                lastDoneOn,
                lastDoneKm,
                lastServiceRecordId,
                nextDueOn,
                nextDueKm,
                dueOn,
                dueOn != null && !dueOn.equals(nextDueOn),
                version);
    }
}
