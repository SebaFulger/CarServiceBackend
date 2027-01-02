package com.carservice.jobtemplate;

import com.carservice.tenancy.TenantOwnedEntity;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.util.UUID;
import org.hibernate.annotations.Immutable;

/** A line never changes. The template gets new ones instead. */
@Entity
@Immutable
@Table(name = "job_template_lines")
class JobTemplateLine extends TenantOwnedEntity {

    private UUID jobTemplateId;
    private int position;

    @Enumerated(EnumType.STRING)
    private WorkLineKind kind;

    private String description;
    private BigDecimal quantity;
    private BigDecimal unitPrice;

    protected JobTemplateLine() {}

    JobTemplateLine(UUID jobTemplateId, int position, TemplateLine content) {
        this.jobTemplateId = jobTemplateId;
        this.position = position;
        this.kind = content.kind();
        this.description = content.description();
        this.quantity = content.quantity();
        this.unitPrice = content.unitPrice();
    }

    TemplateLine content() {
        return new TemplateLine(kind, description, quantity, unitPrice);
    }

    UUID getJobTemplateId() {
        return jobTemplateId;
    }
}
