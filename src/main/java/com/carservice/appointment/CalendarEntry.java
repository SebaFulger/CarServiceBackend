package com.carservice.appointment;

import com.carservice.tenancy.BusinessEntity;
import jakarta.persistence.DiscriminatorColumn;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Inheritance;
import jakarta.persistence.InheritanceType;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.SoftDelete;
import org.hibernate.annotations.SoftDeleteType;
import org.jspecify.annotations.Nullable;

/** A visit or time off. They share a table, because one constraint has to see both (ADR 0026). */
@Entity
@Table(name = "appointments")
@Inheritance(strategy = InheritanceType.SINGLE_TABLE)
@DiscriminatorColumn(name = "kind")
@SoftDelete(strategy = SoftDeleteType.TIMESTAMP, columnName = "deleted_at")
abstract class CalendarEntry extends BusinessEntity {

    private UUID mechanicId;
    private Instant startsAt;
    private Instant endsAt;
    private String notes;

    @Enumerated(EnumType.STRING)
    private AppointmentStatus status;

    protected void set(Slot slot, @Nullable UUID mechanicId, AppointmentStatus status, @Nullable String notes) {
        this.startsAt = slot.startsAt();
        this.endsAt = slot.endsAt();
        this.mechanicId = mechanicId;
        this.status = status;
        this.notes = notes;
    }

    Slot slot() {
        return new Slot(startsAt, endsAt);
    }

    @Nullable
    UUID getMechanicId() {
        return mechanicId;
    }

    AppointmentStatus getStatus() {
        return status;
    }

    @Nullable
    String getNotes() {
        return notes;
    }
}
