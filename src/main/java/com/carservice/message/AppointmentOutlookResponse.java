package com.carservice.message;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * @param announced the time that the customer of now counts on because of a message, or null
 * @param ifConfirmed null unless it can still be confirmed, and the next unless it can be cancelled
 */
record AppointmentOutlookResponse(
        @Nullable AnnouncedTime announced,
        AnnouncementOutlook now,
        List<FormerCustomer> formerCustomers,
        @Nullable AnnouncementOutlook ifConfirmed,
        @Nullable AnnouncementOutlook ifCancelled) {

    /** On the clock of the shop. */
    record AnnouncedTime(LocalDate day, LocalTime startTime) {

        static AnnouncedTime of(Instant startsAt, ZoneId zone) {
            ZonedDateTime local = startsAt.atZone(zone);
            return new AnnouncedTime(local.toLocalDate(), local.toLocalTime());
        }
    }
}
