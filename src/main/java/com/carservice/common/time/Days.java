package com.carservice.common.time;

import com.carservice.common.error.ApiException;
import com.carservice.common.error.FieldErrorCode;
import java.time.LocalDate;
import org.jspecify.annotations.Nullable;

/** Rules for calendar days that people send. */
public final class Days {

    /** Any earlier day is a slip, such as 0026 for 2026. */
    private static final LocalDate FIRST = LocalDate.of(1950, 1, 1);

    private Days() {}

    /** For every list that can be narrowed to some days with the parameters {@code from} and {@code to}. */
    public static void requireInOrder(@Nullable LocalDate from, @Nullable LocalDate to) {
        if (from != null && to != null && to.isBefore(from)) {
            throw ApiException.invalidField("to", FieldErrorCode.OUT_OF_RANGE);
        }
    }

    /** For what needs both {@code from} and {@code to}. Both days count. */
    public static void requirePeriod(LocalDate from, LocalDate to, int mostDays) {
        requireInOrder(from, to);
        if (to.isAfter(from.plusDays(mostDays - 1))) {
            throw ApiException.invalidField("to", FieldErrorCode.OUT_OF_RANGE);
        }
    }

    /** For the day of something that was done. */
    public static void requireNotAfter(LocalDate today, LocalDate day, String field) {
        if (day.isBefore(FIRST)) {
            throw ApiException.invalidField(field, FieldErrorCode.OUT_OF_RANGE);
        }
        if (day.isAfter(today)) {
            throw ApiException.invalidField(field, FieldErrorCode.IN_FUTURE);
        }
    }
}
