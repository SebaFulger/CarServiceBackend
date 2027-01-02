package com.carservice.appointment;

import com.carservice.user.MechanicSummary;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

record TimeOffResponse(
        UUID id,
        @Nullable MechanicSummary mechanic,
        LocalDate fromDay,
        LocalDate toDay,
        @Nullable String notes) {

    static TimeOffResponse from(TimeOffRow row, ZoneId zone) {
        TimeOffDetails details = row.timeOff().details(zone);
        return new TimeOffResponse(
                row.timeOff().getId(),
                row.mechanic() == null ? null : MechanicSummary.from(row.mechanic()),
                details.fromDay(),
                details.toDay(),
                details.notes());
    }
}
