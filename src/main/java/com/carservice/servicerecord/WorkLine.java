package com.carservice.servicerecord;

import com.carservice.jobtemplate.WorkLineKind;
import com.carservice.tenancy.TenantOwnedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.util.UUID;
import org.hibernate.annotations.Immutable;

/** Labour or a part. A line never changes: the job gets new ones instead. */
@Entity
@Immutable
@Table(name = "work_lines")
class WorkLine extends TenantOwnedEntity {

    private UUID serviceRecordId;
    private int position;

    @Enumerated(EnumType.STRING)
    private WorkLineKind kind;

    private String description;
    private BigDecimal quantity;
    private BigDecimal unitPrice;

    /** Computed by the database. Only for queries. */
    @Column(insertable = false, updatable = false)
    private BigDecimal lineTotal;

    protected WorkLine() {}

    WorkLine(UUID serviceRecordId, int position, LineDetails details) {
        this.serviceRecordId = serviceRecordId;
        this.position = position;
        this.kind = details.kind();
        this.description = details.description();
        this.quantity = details.quantity();
        this.unitPrice = details.unitPrice();
    }

    LineDetails details() {
        return new LineDetails(kind, description, quantity, unitPrice);
    }
}
