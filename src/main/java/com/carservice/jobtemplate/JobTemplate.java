package com.carservice.jobtemplate;

import com.carservice.tenancy.BusinessEntity;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.List;
import org.hibernate.annotations.SoftDelete;
import org.hibernate.annotations.SoftDeleteType;

/** A common job, which fills in the form for new work. The work does not point back at it. */
@Entity
@Table(name = "job_templates")
@SoftDelete(strategy = SoftDeleteType.TIMESTAMP, columnName = "deleted_at")
class JobTemplate extends BusinessEntity {

    private String name;
    private String description;
    private String warrantyNote;

    protected JobTemplate() {}

    JobTemplate(JobTemplateDetails details) {
        setDetails(details);
    }

    void updateDetails(JobTemplateDetails details, Instant now) {
        setDetails(details);
        touch(now);
    }

    private void setDetails(JobTemplateDetails details) {
        this.name = details.name();
        this.description = details.description();
        this.warrantyNote = details.warrantyNote();
    }

    /** @param lines its own, which are rows of another table */
    JobTemplateDetails details(List<TemplateLine> lines) {
        return new JobTemplateDetails(name, description, warrantyNote, lines);
    }
}
