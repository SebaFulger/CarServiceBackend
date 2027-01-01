package com.carservice.appointment;

import jakarta.validation.constraints.NotNull;
import java.time.DayOfWeek;
import java.time.LocalTime;
import java.util.List;
import java.util.stream.Stream;

/** When a shop is open on one day of the week. They draw the calendar and refuse nothing. */
record OpeningHours(
        @NotNull DayOfWeek weekday,
        @NotNull LocalTime opens,
        @NotNull LocalTime closes) {

    /** Until somebody changes them. */
    static final List<OpeningHours> USUAL = Stream.of(
                    DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY)
            .map(day -> new OpeningHours(day, LocalTime.of(8, 0), LocalTime.of(17, 0)))
            .toList();
}
