package com.carservice.appointment;

import java.time.LocalDate;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * Whole days on the calendar of the shop.
 *
 * @param mechanicId null if the whole shop is closed
 * @param toDay inclusive
 */
record TimeOffDetails(
        @Nullable UUID mechanicId,
        LocalDate fromDay,
        LocalDate toDay,
        @Nullable String notes) {}
