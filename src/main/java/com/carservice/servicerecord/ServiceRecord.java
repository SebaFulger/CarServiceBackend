package com.carservice.servicerecord;

import com.carservice.tenancy.BusinessEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;
import org.hibernate.annotations.SoftDelete;
import org.hibernate.annotations.SoftDeleteType;
import org.jspecify.annotations.Nullable;

@Entity
@Table(name = "service_records")
@SoftDelete(strategy = SoftDeleteType.TIMESTAMP, columnName = "deleted_at")
class ServiceRecord extends BusinessEntity {

    @Column(updatable = false)
    private UUID vehicleId;

    /** Who brought the vehicle in. Stays when the vehicle is sold (ADR 0014). */
    @Column(updatable = false)
    private UUID customerId;

    private UUID mechanicId;
    private LocalDate serviceDate;
    private int mileageKm;
    private String description;
    private BigDecimal total;

    /** Computed by the database from the description. Only for queries. */
    @Column(insertable = false, updatable = false)
    private String searchText;

    protected ServiceRecord() {}

    ServiceRecord(UUID vehicleId, @Nullable UUID customerId, WorkDetails details) {
        this.vehicleId = vehicleId;
        this.customerId = customerId;
        updateDetails(details);
    }

    final void updateDetails(WorkDetails details) {
        this.mechanicId = details.mechanicId();
        this.serviceDate = details.serviceDate();
        this.mileageKm = details.mileageKm();
        this.description = details.description();
        this.total = details.total();
    }

    WorkDetails details() {
        return new WorkDetails(mechanicId, serviceDate, mileageKm, description, total);
    }

    LocalDate getServiceDate() {
        return serviceDate;
    }

    int getMileageKm() {
        return mileageKm;
    }

    UUID getMechanicId() {
        return mechanicId;
    }
}
