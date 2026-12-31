package com.carservice.message;

import com.carservice.appointment.NoticeKind;
import com.carservice.jobtemplate.JobTemplateSummary;
import java.time.LocalDate;
import org.jspecify.annotations.Nullable;

/**
 * @param estimated whether the day comes from the kilometres and not from the months
 * @param jobTemplate only for maintenance
 */
record DueItemResponse(
        NoticeKind kind,
        LocalDate dueOn,
        @Nullable Integer dueKm,
        boolean estimated,
        @Nullable JobTemplateSummary jobTemplate) {}
