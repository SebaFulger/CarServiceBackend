package com.carservice.servicerecord;

import com.carservice.tenancy.BusinessEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.hibernate.annotations.SoftDelete;
import org.hibernate.annotations.SoftDeleteType;
import org.jspecify.annotations.Nullable;

@Entity
@Table(name = "service_records")
@SoftDelete(strategy = SoftDeleteType.TIMESTAMP, columnName = "deleted_at")
public class ServiceRecord extends BusinessEntity {

    @Column(updatable = false)
    private UUID vehicleId;

    /** Who brought the vehicle in. Stays when the vehicle is sold (ADR 0014). */
    @Column(updatable = false)
    private UUID customerId;

    private UUID mechanicId;
    private LocalDate serviceDate;
    private int mileageKm;
    private String description;

    @Enumerated(EnumType.STRING)
    private ServiceRecordStatus status;

    private String warrantyNote;

    /** The sum of the lines, which are rows of their own. */
    private BigDecimal total;

    /** Computed by the database from the description. Only for queries. */
    @Column(insertable = false, updatable = false)
    private String searchText;

    protected ServiceRecord() {}

    ServiceRecord(UUID vehicleId, @Nullable UUID customerId, WorkDetails details) {
        this.vehicleId = vehicleId;
        this.customerId = customerId;
        setDetails(details);
    }

    void updateDetails(WorkDetails details, Instant now) {
        setDetails(details);
        touch(now);
    }

    private void setDetails(WorkDetails details) {
        this.mechanicId = details.mechanicId();
        this.serviceDate = details.serviceDate();
        this.mileageKm = details.mileageKm();
        this.description = details.description();
        this.status = details.status();
        this.warrantyNote = details.warrantyNote();
        this.total = details.total();
    }

    public UUID getVehicleId() {
        return vehicleId;
    }

    /** @param lines and jobTemplateIds its own, which are rows of other tables */
    WorkDetails details(List<LineDetails> lines, Set<UUID> jobTemplateIds) {
        return new WorkDetails(
                mechanicId, serviceDate, mileageKm, description, status, warrantyNote, lines, jobTemplateIds, total);
    }
}
