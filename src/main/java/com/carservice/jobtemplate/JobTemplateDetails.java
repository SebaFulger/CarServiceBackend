package com.carservice.jobtemplate;

import java.util.List;
import org.jspecify.annotations.Nullable;

/** What people enter about a common job, in the form it is stored. */
record JobTemplateDetails(
        String name,
        @Nullable String description,
        @Nullable String warrantyNote,
        List<TemplateLine> lines,
        @Nullable Integer intervalKm,
        @Nullable Integer intervalMonths) {

    /** @param lines null for none */
    JobTemplateDetails {
        lines = lines == null
                ? List.of()
                : lines.stream().map(TemplateLine::asStored).toList();
    }

    /** @param lines null for none */
    JobTemplateDetails(
            String name,
            @Nullable String description,
            @Nullable String warrantyNote,
            List<TemplateLine> lines,
            MaintenanceInterval maintenance) {
        this(name, description, warrantyNote, lines, maintenance.intervalKm(), maintenance.intervalMonths());
    }

    MaintenanceInterval maintenance() {
        return new MaintenanceInterval(intervalKm, intervalMonths);
    }
}
