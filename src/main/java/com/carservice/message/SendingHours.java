package com.carservice.message;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import org.springframework.stereotype.Component;

/**
 * When a customer may be written to, on the clock of the shop: not at night, reminders not before 10:00, and on Sundays only
 * about appointments (ADR 0023).
 */
@Component
class SendingHours {

    static final int REMINDERS_FROM = 10;

    private final int fromHour;
    private final int toHour;

    SendingHours(MessageProperties settings) {
        this.fromHour = settings.fromHour();
        this.toHour = settings.toHour();
    }

    boolean allow(Instant moment, ZoneId zone, MessageKind kind) {
        return firstFrom(moment, zone, kind).equals(moment);
    }

    /** The first moment from the given one on. That one itself, if it is allowed. */
    Instant firstFrom(Instant earliest, ZoneId zone, MessageKind kind) {
        // For a local stack, where nobody is woken up and a test must not depend on the time of day.
        if (fromHour == 0 && toHour == 24) {
            return earliest;
        }
        // What a colleague has just done is no reminder.
        int opens = kind == MessageKind.APPOINTMENT ? fromHour : Math.max(fromHour, REMINDERS_FROM);
        ZonedDateTime local = earliest.atZone(zone);
        LocalDate day = local.getHour() < toHour
                ? local.toLocalDate()
                : local.toLocalDate().plusDays(1);
        while (!kind.isAboutAppointment() && day.getDayOfWeek() == DayOfWeek.SUNDAY) {
            day = day.plusDays(1);
        }
        Instant start = day.atTime(LocalTime.of(opens, 0)).atZone(zone).toInstant();
        return start.isAfter(earliest) ? start : earliest;
    }
}
