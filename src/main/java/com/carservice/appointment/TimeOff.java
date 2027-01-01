package com.carservice.appointment;

import jakarta.persistence.DiscriminatorValue;
import jakarta.persistence.Entity;
import java.time.LocalDate;
import java.time.ZoneId;

/** Days on which a colleague is away, or the whole shop is closed. */
@Entity
@DiscriminatorValue("TIME_OFF")
class TimeOff extends CalendarEntry {

    protected TimeOff() {}

    /** Confirmed, which is what keeps a mechanic from being booked. */
    TimeOff(TimeOffDetails details, ZoneId zone) {
        set(
                Slot.ofDays(details.fromDay(), details.toDay(), zone),
                details.mechanicId(),
                AppointmentStatus.CONFIRMED,
                details.notes());
    }

    TimeOffDetails details(ZoneId zone) {
        LocalDate dayAfter = LocalDate.ofInstant(slot().endsAt(), zone);
        return new TimeOffDetails(
                getMechanicId(), LocalDate.ofInstant(slot().startsAt(), zone), dayAfter.minusDays(1), getNotes());
    }
}
