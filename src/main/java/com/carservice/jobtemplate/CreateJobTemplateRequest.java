package com.carservice.jobtemplate;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

record CreateJobTemplateRequest(
        @NotBlank @Size(max = 120) String name,
        @Size(max = 4000) String description,
        @Size(max = 200) String warrantyNote,
        @Size(max = 50) List<@NotNull @Valid TemplateLine> lines,
        @Valid MaintenanceInterval maintenance) {

    JobTemplateDetails details() {
        return new JobTemplateDetails(
                name, description, warrantyNote, lines, maintenance == null ? MaintenanceInterval.NONE : maintenance);
    }
}
