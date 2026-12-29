package com.carservice.common.time;

import com.carservice.common.error.ApiException;
import com.carservice.common.error.FieldErrorCode;
import java.time.LocalDate;
import org.jspecify.annotations.Nullable;

/** The rule for every list that can be narrowed to some days with the parameters {@code from} and {@code to}. */
public final class Days {

    private Days() {}

    public static void requireInOrder(@Nullable LocalDate from, @Nullable LocalDate to) {
        if (from != null && to != null && to.isBefore(from)) {
            throw ApiException.invalidField("to", FieldErrorCode.OUT_OF_RANGE);
        }
    }
}
