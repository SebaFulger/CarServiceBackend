package com.carservice.message;

import com.carservice.appointment.NoticeKind;
import com.carservice.jobtemplate.JobTemplateSummary;
import java.time.LocalDate;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** One thing that a vehicle needs. The constructors are for the queries. */
record DueItem(UUID vehicleId, DueItemResponse answer) {

    /** One of the papers. */
    DueItem(UUID vehicleId, NoticeKind paper, LocalDate dueOn) {
        this(vehicleId, new DueItemResponse(paper, dueOn, null, false, null));
    }

    /** @param byMonths null if it only comes back by kilometres */
    DueItem(
            UUID vehicleId,
            LocalDate dueOn,
            @Nullable LocalDate byMonths,
            @Nullable Integer dueKm,
            UUID jobTemplateId,
            String jobTemplate) {
        this(
                vehicleId,
                new DueItemResponse(
                        NoticeKind.MAINTENANCE,
                        dueOn,
                        dueKm,
                        !dueOn.equals(byMonths),
                        new JobTemplateSummary(jobTemplateId, jobTemplate)));
    }

    LocalDate dueOn() {
        return answer.dueOn();
    }
}
