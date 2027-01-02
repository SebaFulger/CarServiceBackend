package com.carservice.appointment;

import com.carservice.common.error.ApiException;
import com.carservice.common.error.FieldErrorCode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;

/** The moments that a day and two times on the clock of a shop mean. No client works them out (ADR 0026). */
record Slot(Instant startsAt, Instant endsAt) {

    /** @throws ApiException with OUT_OF_RANGE for an end that is not after the start, and for a time that does not exist */
    static Slot of(LocalDate day, LocalTime startTime, LocalTime endTime, ZoneId zone) {
        if (!endTime.isAfter(startTime)) {
            throw ApiException.invalidField("endTime", FieldErrorCode.OUT_OF_RANGE);
        }
        return new Slot(
                momentOf(day.atTime(startTime), zone, "startTime"), momentOf(day.atTime(endTime), zone, "endTime"));
    }

    /** From the first midnight to the one after the last day, which are 25 hours on a day in October. */
    static Slot ofDays(LocalDate from, LocalDate to, ZoneId zone) {
        return new Slot(
                from.atStartOfDay(zone).toInstant(),
                to.plusDays(1).atStartOfDay(zone).toInstant());
    }

    /** Java moves a time that the clock skips in spring. Of an hour that comes twice in autumn it takes the first. */
    private static Instant momentOf(LocalDateTime time, ZoneId zone, String field) {
        if (zone.getRules().getValidOffsets(time).isEmpty()) {
            throw ApiException.invalidField(field, FieldErrorCode.OUT_OF_RANGE);
        }
        return time.atZone(zone).toInstant();
    }
}
