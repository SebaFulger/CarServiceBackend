package com.carservice.appointment;

import jakarta.persistence.DiscriminatorValue;
import jakarta.persistence.Entity;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Objects;
import java.util.UUID;

/** A visit of a customer, or of somebody whose car nobody knows yet. */
@Entity
@DiscriminatorValue("VISIT")
class Appointment extends CalendarEntry {

    private UUID vehicleId;

    /** Who has the appointment. Stays when the vehicle is sold. */
    private UUID customerId;

    private String contactName;
    private String contactPhone;
    private UUID serviceRecordId;

    /** The time the customer was told last. Only {@link AppointmentRepository#setAnnounced} sets it. */
    private Instant announcedStartsAt;

    protected Appointment() {}

    Appointment(AppointmentDetails details, ZoneId zone) {
        change(details, zone);
    }

    final void change(AppointmentDetails details, ZoneId zone) {
        set(details.slot(zone), details.mechanicId(), details.status(), details.notes());
        if (!Objects.equals(customerId, details.customerId())) {
            // Another customer has heard of nothing yet.
            this.announcedStartsAt = null;
        }
        this.vehicleId = details.vehicleId();
        this.customerId = details.customerId();
        this.contactName = details.contactName();
        this.contactPhone = details.contactPhone();
        this.serviceRecordId = details.serviceRecordId();
    }

    AppointmentDetails details(ZoneId zone) {
        LocalDateTime start = LocalDateTime.ofInstant(slot().startsAt(), zone);
        return new AppointmentDetails(
                start.toLocalDate(),
                start.toLocalTime(),
                LocalDateTime.ofInstant(slot().endsAt(), zone).toLocalTime(),
                getStatus(),
                getMechanicId(),
                vehicleId,
                customerId,
                contactName,
                contactPhone,
                getNotes(),
                serviceRecordId);
    }

    AnnouncedVisit announced() {
        return new AnnouncedVisit(getId(), getStatus(), vehicleId, customerId, slot().startsAt(), announcedStartsAt);
    }
}
