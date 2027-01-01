package com.carservice.maintenance;

import com.carservice.tenancy.TenantOwnedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.LocalDate;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * That a job was of some type, or that another shop did such work. It counts only while it has a day. Whoever writes it
 * holds the lock on the vehicle.
 */
@Entity
@Table(name = "work_types")
class WorkType extends TenantOwnedEntity {

    @Column(updatable = false)
    private UUID vehicleId;

    @Column(updatable = false)
    private UUID jobTemplateId;

    /** Null for work of another shop. */
    @Column(updatable = false)
    private UUID serviceRecordId;

    private LocalDate doneOn;
    private Integer doneKm;

    protected WorkType() {}

    WorkType(UUID vehicleId, UUID jobTemplateId, @Nullable UUID serviceRecordId) {
        this.vehicleId = vehicleId;
        this.jobTemplateId = jobTemplateId;
        this.serviceRecordId = serviceRecordId;
    }

    void markDone(LocalDate day, @Nullable Integer mileageKm) {
        this.doneOn = day;
        this.doneKm = mileageKm;
    }

    void markNotDone() {
        this.doneOn = null;
        this.doneKm = null;
    }

    boolean isDone() {
        return doneOn != null;
    }

    UUID getJobTemplateId() {
        return jobTemplateId;
    }

    @Nullable
    UUID getServiceRecordId() {
        return serviceRecordId;
    }

    @Nullable
    LocalDate getDoneOn() {
        return doneOn;
    }

    @Nullable
    Integer getDoneKm() {
        return doneKm;
    }
}
