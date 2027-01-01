package com.carservice.maintenance;

import com.carservice.jobtemplate.JobTemplateSummary;
import java.util.UUID;

record TypeOfJob(UUID serviceRecordId, JobTemplateSummary type) {

    /** For the query. */
    TypeOfJob(UUID serviceRecordId, UUID jobTemplateId, String name) {
        this(serviceRecordId, new JobTemplateSummary(jobTemplateId, name));
    }
}
