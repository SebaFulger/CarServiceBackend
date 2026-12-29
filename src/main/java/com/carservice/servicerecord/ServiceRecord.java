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

@Entity
@Table(name = "service_records")
@SoftDelete(strategy = SoftDeleteType.TIMESTAMP, columnName = "deleted_at")
class ServiceRecord extends BusinessEntity {

    @Column(updatable = false)
    private UUID vehicleId;

    private UUID mechanicId;
    private LocalDate serviceDate;
    private int mileageKm;
    private String description;
    private BigDecimal total;

    /** Computed by the database from the description. Only for queries. */
    @Column(insertable = false, updatable = false)
    private String searchText;

    protected ServiceRecord() {}

    ServiceRecord(UUID vehicleId, WorkDetails details) {
        this.vehicleId = vehicleId;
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

    UUID getMechanicId() {
        return mechanicId;
    }
}
