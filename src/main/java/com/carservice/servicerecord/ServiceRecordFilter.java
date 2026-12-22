package com.carservice.servicerecord;

import java.time.LocalDate;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Both days count. Whatever is null does not limit the list. */
record ServiceRecordFilter(
        @Nullable String text,
        @Nullable UUID vehicleId,
        @Nullable UUID mechanicId,
        @Nullable LocalDate from,
        @Nullable LocalDate to) {}
