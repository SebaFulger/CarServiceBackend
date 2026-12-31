package com.carservice.report;

import java.time.LocalDate;
import org.jspecify.annotations.Nullable;

/** @param oldestDay null if there are none */
record OpenJobs(int count, @Nullable LocalDate oldestDay) {

    /** For the query. */
    OpenJobs(long count, @Nullable LocalDate oldestDay) {
        this(Math.toIntExact(count), oldestDay);
    }
}
