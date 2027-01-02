package com.carservice.message;

import com.carservice.appointment.NoticeKind;
import com.carservice.jobtemplate.JobTemplateSummary;
import java.time.LocalDate;
import org.jspecify.annotations.Nullable;

/**
 * @param estimated whether the day comes from the kilometres and not from the months
 * @param jobTemplate only for maintenance
 * @param told the last time the customer heard of it, or will
 */
record DueItemResponse(
        NoticeKind kind,
        LocalDate dueOn,
        @Nullable Integer dueKm,
        boolean estimated,
        @Nullable JobTemplateSummary jobTemplate,
        @Nullable ToldResponse told) {

    static DueItemResponse from(DueItem item, @Nullable ToldResponse told) {
        return new DueItemResponse(
                item.kind(), item.dueOn(), item.dueKm(), item.isEstimated(), item.jobTemplate(), told);
    }
}
