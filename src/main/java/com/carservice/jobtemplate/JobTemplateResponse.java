package com.carservice.jobtemplate;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

public record JobTemplateResponse(
        UUID id,
        String name,
        @Nullable String description,
        @Nullable String warrantyNote,
        List<TemplateLine> lines,
        MaintenanceInterval maintenance,
        Instant updatedAt,
        int version) {

    static JobTemplateResponse from(JobTemplate template, List<TemplateLine> lines) {
        JobTemplateDetails details = template.details(lines);
        return new JobTemplateResponse(
                template.getId(),
                details.name(),
                details.description(),
                details.warrantyNote(),
                details.lines(),
                details.maintenance(),
                template.getUpdatedAt(),
                template.getVersion());
    }
}
