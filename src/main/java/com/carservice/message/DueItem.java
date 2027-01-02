package com.carservice.message;

import com.carservice.appointment.NoticeKind;
import com.carservice.jobtemplate.JobTemplateSummary;
import java.time.LocalDate;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * One thing that a vehicle needs. The other constructors are for the queries.
 *
 * @param byMonths when maintenance comes back by its months. Null if it only does by kilometres, and for a paper
 * @param dueKm when it comes back by its kilometres, or null
 * @param jobTemplate null for a paper
 */
record DueItem(
        Topic topic,
        LocalDate dueOn,
        @Nullable LocalDate byMonths,
        @Nullable Integer dueKm,
        @Nullable JobTemplateSummary jobTemplate) {

    /** One of the papers. */
    DueItem(UUID vehicleId, UUID customerId, MessageKind paper, LocalDate expiresOn) {
        this(new Topic(customerId, vehicleId, paper, vehicleId, expiresOn), expiresOn, null, null, null);
    }

    DueItem(
            UUID vehicleId,
            UUID customerId,
            LocalDate dueOn,
            @Nullable LocalDate byMonths,
            @Nullable Integer dueKm,
            UUID jobTemplateId,
            String jobTemplate,
            LocalDate lastDoneOn) {
        this(
                new Topic(customerId, vehicleId, MessageKind.MAINTENANCE, jobTemplateId, lastDoneOn),
                dueOn,
                byMonths,
                dueKm,
                new JobTemplateSummary(jobTemplateId, jobTemplate));
    }

    UUID vehicleId() {
        return topic.vehicleId();
    }

    NoticeKind kind() {
        return topic.kind().setting();
    }

    /** Whether the day comes from the kilometres and not from the months. */
    boolean isEstimated() {
        return jobTemplate != null && !dueOn.equals(byMonths);
    }
}
