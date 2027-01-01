package com.carservice.document;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** One line of a CSV file. */
interface ExportRow {

    UUID id();

    /** In the order of the columns. */
    List<@Nullable Object> cells(Wording words, ZoneId zone);

    static @Nullable LocalDate day(@Nullable Instant moment, ZoneId zone) {
        return moment == null ? null : LocalDate.ofInstant(moment, zone);
    }
}
